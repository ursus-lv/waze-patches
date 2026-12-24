package app.template.extension.waze;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Saves theme packs to files, and restores them without asking Waze's server.
 *
 * Waze's server only describes a pack to users in the countries of its campaign. Waze asks for this
 * description when a pack is selected, and again later to check that the pack is still available.
 * For the items of a saved pack, both are answered from the saved copy.
 *
 * A pack has up to three items: a car, a mood and a voice. A pack file is a ZIP file with the
 * description of the items (pack.json) and the ZIP file that Waze downloads for each of them.
 */
@SuppressWarnings("unused")
public final class ThemePacks {
    static final String TAG = "ThemePacks";

    /** The items of a pack, in the order in which Waze passes them. */
    static final String[] TYPES = {"car", "mood", "voice"};

    private static final String DESCRIPTION_FILE = "pack.json";
    private static final int FORMAT = 1;
    private static final long MAX_FILE_SIZE = 200L * 1024 * 1024;
    private static final String DOWNLOAD_FOLDER = Environment.DIRECTORY_DOWNLOADS + "/Waze packs";

    /** Saving, importing and deleting run here, one at a time. */
    static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The saved packs, newest first. Null until they are read. */
    private static List<Pack> packs;

    private ThemePacks() {
    }

    static final class Pack {
        final File folder;
        final JSONObject description;

        Pack(File folder, JSONObject description) {
            this.folder = folder;
            this.description = description;
        }

        String name() {
            return description.optString("name", "Waze pack");
        }

        JSONObject item(String type) {
            return description.optJSONObject(type);
        }

        File zip(String type) {
            return new File(folder, type + ".zip");
        }

        /** Such as "car, mood, voice". */
        String contents() {
            List<String> types = new ArrayList<>();
            for (String type : TYPES) {
                if (item(type) != null) types.add(type);
            }
            return String.join(", ", types);
        }

        /** Whether every item of the other pack is also in this one. */
        private boolean contains(Pack other) {
            for (String type : TYPES) {
                JSONObject otherItem = other.item(type);
                if (otherItem == null) continue;
                JSONObject item = item(type);
                if (item == null || !item.optString("key").equals(otherItem.optString("key"))) return false;
            }
            return true;
        }

        /** Whether this is a later save of the other pack, with the same items or more. */
        private boolean replaces(Pack other) {
            return contains(other) && (other.contains(this) || name().equals(other.name()));
        }
    }

    // region Called by the patch

    /**
     * Called when Waze asks its server to describe items. An item that is not asked for is null.
     * Returns null to let Waze ask, or the result of the call.
     */
    public static Object describe(Object source, String car, String mood, String voice,
                                  Object continuation) {
        // Waze continues an earlier call.
        if (car == null && mood == null && voice == null) return null;
        try {
            String[] keys = {car, mood, voice};
            Object[] saved = new Object[TYPES.length];
            boolean anySaved = false;
            boolean allSaved = true;
            for (int i = 0; i < TYPES.length; i++) {
                if (keys[i] == null) continue;
                JSONObject item = findItem(TYPES[i], keys[i]);
                if (item == null) {
                    allSaved = false;
                    continue;
                }
                saved[i] = WazeTypes.box(WazeTypes.fromJson(TYPES[i], item));
                keys[i] = null;
                anySaved = true;
            }
            if (!anySaved) return null;
            if (allSaved) return WazeTypes.descriptions(saved);

            // Ask the server for the other items only, and add the saved ones to its answer.
            return WazeTypes.describe(source, keys, WazeTypes.continuation(
                    WazeTypes.contextOf(continuation),
                    result -> {
                        Object merged;
                        try {
                            merged = merge(result, saved, keys);
                        } catch (Throwable t) {
                            Log.e(TAG, "Could not add the saved items", t);
                            merged = result;
                        }
                        WazeTypes.resume(continuation, WazeTypes.box(merged));
                    }), result -> merge(result, saved, keys));
        } catch (Throwable t) {
            Log.e(TAG, "Could not use the saved packs", t);
            return null;
        }
    }

    /**
     * Called when Waze downloads the ZIP file of an item.
     * Returns null to let Waze download it, or the result of the call.
     */
    public static Object download(String url, String destination, Object continuation) {
        // Waze continues an earlier call.
        if (url == null || destination == null) return null;
        try {
            File zip = findZip(url);
            if (zip == null) return null;
            File target = new File(destination);
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            copy(zip, target);
            return WazeTypes.unit();
        } catch (Throwable t) {
            Log.e(TAG, "Could not use the saved file", t);
            return null;
        }
    }

    // endregion

    /**
     * Adds the saved items to the server's answer. If the server can't be reached, only the items
     * that it was asked for have failed. Waze then keeps using them if it has their files.
     */
    private static Object merge(Object result, Object[] saved, String[] asked) throws Exception {
        boolean failed = WazeTypes.isFailure(result);
        Object[] answered = failed ? null : WazeTypes.items(result);
        Object[] all = saved.clone();
        for (int i = 0; i < all.length; i++) {
            if (asked[i] != null) all[i] = failed ? WazeTypes.box(result) : answered[i];
        }
        return WazeTypes.descriptions(all);
    }

    // region Saving

    /** Saves the items with these keys, which are in the order of TYPES and null if not selected. */
    static void save(String name, String[] keys, Runnable whenDone) {
        toast("Saving the pack...");
        try {
            WazeTypes.describeForSaving(keys, result -> EXECUTOR.execute(() -> {
                try {
                    toast(save(name, keys, result));
                } catch (Throwable t) {
                    Log.e(TAG, "Could not save the pack", t);
                    toast("Could not save the pack: " + message(t));
                }
                if (whenDone != null) MAIN.post(whenDone);
            }));
        } catch (Throwable t) {
            Log.e(TAG, "Could not save the pack", t);
            toast("Could not save the pack: " + message(t));
        }
    }

    /** Returns the message to show. */
    private static String save(String name, String[] keys, Object result) throws Exception {
        if (WazeTypes.isFailure(result)) {
            throw new IOException("Waze did not get the pack from its server");
        }
        Object[] items = WazeTypes.items(result);
        File folder = newFolder();
        JSONObject description = new JSONObject()
                .put("format", FORMAT)
                .put("name", name)
                .put("saved", System.currentTimeMillis());
        List<String> missing = new ArrayList<>();
        boolean kept = false;
        try {
            Pack pack = new Pack(folder, description);
            for (int i = 0; i < TYPES.length; i++) {
                if (keys[i] == null) continue;
                String type = TYPES[i];
                try {
                    Object item = WazeTypes.unbox(items[i]);
                    if (item == null || WazeTypes.isFailure(item)) {
                        throw new IOException("Not available from the server");
                    }
                    JSONObject json = WazeTypes.toJson(type, item).put("key", keys[i]);
                    String url = json.optString("zip");
                    if (!url.isEmpty()) {
                        File saved = findZip(url);
                        if (saved != null) copy(saved, pack.zip(type));
                        else download(url, pack.zip(type));
                    }
                    check(type, json, pack.zip(type));
                    description.put(type, json);
                } catch (Exception e) {
                    Log.e(TAG, "Could not save the " + type, e);
                    pack.zip(type).delete();
                    missing.add(type);
                }
            }
            if (pack.contents().isEmpty()) {
                throw new IOException("Waze's server did not give any of its items");
            }
            // The copy inside Waze comes first, so the pack can be restored even if the other fails.
            add(pack);
            kept = true;

            String message = "Saved \"" + name + "\" (" + pack.contents() + ")";
            try {
                exportToDownloads(pack);
                message += " to " + DOWNLOAD_FOLDER;
            } catch (Exception e) {
                Log.e(TAG, "Could not write to the Download folder", e);
                message += " in Waze only. The file in " + DOWNLOAD_FOLDER + " could not be written";
            }
            if (!missing.isEmpty()) message += ". Not saved: " + String.join(", ", missing);
            return message;
        } finally {
            if (!kept) deleteFolder(folder);
        }
    }

    private static void download(String address, File target) throws IOException {
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol())) throw new IOException("Not a secure address");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(20_000);
        connection.setReadTimeout(30_000);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("The server answered " + connection.getResponseCode());
            }
            try (InputStream in = connection.getInputStream();
                 OutputStream out = new FileOutputStream(target)) {
                copy(in, out);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void exportToDownloads(Pack pack) throws Exception {
        ContentResolver resolver = application().getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(pack));
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/zip");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, DOWNLOAD_FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("No file was created");
        try {
            export(pack, uri);
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
        } catch (Exception e) {
            resolver.delete(uri, null, null);
            throw e;
        }
    }

    /** Writes the pack file. */
    static void export(Pack pack, Uri target) throws Exception {
        try (OutputStream out = application().getContentResolver().openOutputStream(target, "w")) {
            if (out == null) throw new IOException("The file can't be written");
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                zip.putNextEntry(new ZipEntry(DESCRIPTION_FILE));
                zip.write(pack.description.toString(2).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                for (String type : TYPES) {
                    File file = pack.zip(type);
                    if (pack.item(type) == null || !file.isFile()) continue;
                    zip.putNextEntry(new ZipEntry(file.getName()));
                    try (InputStream in = new FileInputStream(file)) {
                        copy(in, zip);
                    }
                    zip.closeEntry();
                }
            }
        }
    }

    static String fileName(Pack pack) {
        String name = pack.name().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
        return (name.isEmpty() ? "Waze pack" : name) + ".zip";
    }

    // endregion

    // region Restoring

    /** Reads a pack file that was saved earlier, and adds it to the saved packs. */
    static Pack importPack(Uri source) throws Exception {
        File folder = newFolder();
        File file = new File(folder, "import.tmp");
        boolean kept = false;
        try {
            try (InputStream in = application().getContentResolver().openInputStream(source);
                 OutputStream out = new FileOutputStream(file)) {
                if (in == null) throw new IOException("The file can't be read");
                copy(in, out);
            }
            JSONObject description;
            Pack pack;
            try (ZipFile zip = new ZipFile(file)) {
                ZipEntry entry = zip.getEntry(DESCRIPTION_FILE);
                if (entry == null) throw new IOException("This is not a saved Waze pack");
                File json = new File(folder, DESCRIPTION_FILE);
                extract(zip, entry, json);
                description = readJson(json);
                if (description.optInt("format") != FORMAT) {
                    throw new IOException("This pack was saved by another version of the patch");
                }
                pack = new Pack(folder, description);
                for (String type : TYPES) {
                    JSONObject item = pack.item(type);
                    if (item == null) continue;
                    ZipEntry itemZip = zip.getEntry(type + ".zip");
                    if (itemZip != null) extract(zip, itemZip, pack.zip(type));
                    check(type, item, pack.zip(type));
                }
            }
            if (pack.contents().isEmpty()) throw new IOException("The pack is empty");
            file.delete();
            add(pack);
            kept = true;
            return pack;
        } finally {
            if (!kept) deleteFolder(folder);
        }
    }

    /** Selects the items of the pack, like the button on Waze's own page. Call on the main thread. */
    static void restore(Pack pack) {
        toast("Restoring \"" + pack.name() + "\"...");
        try {
            String[] keys = new String[TYPES.length];
            for (int i = 0; i < TYPES.length; i++) {
                JSONObject item = pack.item(TYPES[i]);
                if (item != null) keys[i] = item.getString("key");
            }
            WazeTypes.select(keys, result -> {
                Throwable error = WazeTypes.failure(result);
                if (error == null) {
                    toast("\"" + pack.name() + "\" is in use");
                } else {
                    Log.e(TAG, "Waze could not use the pack", error);
                    toast("Waze could not use \"" + pack.name() + "\"");
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "Could not restore the pack", t);
            toast("Could not restore the pack: " + message(t));
        }
    }

    /**
     * Checks an item before it is used. A pack file can come from anywhere, and Waze uses these
     * names and the names inside the ZIP file as file names.
     */
    private static void check(String type, JSONObject item, File zip) throws Exception {
        for (String field : new String[]{"key", "id", "name"}) {
            String value = item.getString(field);
            if (value.isEmpty() && !field.equals("name")) throw new IOException("No " + field);
            // The name of a voice is only shown.
            if (type.equals("voice") && field.equals("name")) continue;
            if (isUnsafe(value) || value.contains("/")) throw new IOException("Invalid " + field);
        }
        // Fails here, and not during a restore, if something is missing.
        WazeTypes.fromJson(type, item);

        if (item.optString("zip").isEmpty()) return;
        if (!zip.isFile()) throw new FileNotFoundException("The files of the " + type + " are missing");
        try (ZipFile files = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> entries = files.entries();
            if (!entries.hasMoreElements()) throw new IOException("The " + type + " has no files");
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (isUnsafe(name) || name.startsWith("/")) throw new IOException("Invalid file name");
            }
        }
    }

    private static boolean isUnsafe(String name) {
        return name.contains("..") || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0;
    }

    // endregion

    // region Saved packs

    static synchronized List<Pack> packs() {
        if (packs == null) {
            List<Pack> found = new ArrayList<>();
            try {
                File[] folders = root().listFiles(File::isDirectory);
                if (folders != null) {
                    for (File folder : folders) {
                        File json = new File(folder, DESCRIPTION_FILE);
                        // Left behind if Waze was stopped while it saved a pack.
                        if (!json.isFile() || new File(folder, "import.tmp").exists()) continue;
                        try {
                            found.add(new Pack(folder, readJson(json)));
                        } catch (Exception e) {
                            Log.e(TAG, "Could not read " + folder, e);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "Could not read the saved packs", t);
            }
            sort(found);
            packs = found;
        }
        return new ArrayList<>(packs);
    }

    private static synchronized void add(Pack pack) throws Exception {
        List<Pack> current = packs();
        // Written last, because a folder without it is not used.
        try (OutputStream out = new FileOutputStream(new File(pack.folder, DESCRIPTION_FILE))) {
            out.write(pack.description.toString(2).getBytes(StandardCharsets.UTF_8));
        }
        for (Pack other : new ArrayList<>(current)) {
            if (!other.folder.equals(pack.folder) && pack.replaces(other)) {
                current.remove(other);
                deleteFolder(other.folder);
            }
        }
        current.removeIf(other -> other.folder.equals(pack.folder));
        current.add(pack);
        sort(current);
        packs = current;
    }

    static synchronized void delete(Pack pack) {
        List<Pack> current = packs();
        current.removeIf(other -> other.folder.equals(pack.folder));
        packs = current;
        deleteFolder(pack.folder);
    }

    private static void sort(List<Pack> list) {
        Collections.sort(list, (a, b) ->
                Long.compare(b.description.optLong("saved"), a.description.optLong("saved")));
    }

    /** Waze refers to an item by its ID, and in some places by its name. */
    private static JSONObject findItem(String type, String key) {
        for (Pack pack : packs()) {
            JSONObject item = pack.item(type);
            if (item == null) continue;
            if (key.equals(item.optString("key")) || key.equals(item.optString("id"))) return item;
            if (!type.equals("voice") && key.equals(item.optString("name"))) return item;
        }
        return null;
    }

    private static File findZip(String url) {
        for (Pack pack : packs()) {
            for (String type : TYPES) {
                JSONObject item = pack.item(type);
                if (item == null || !url.equals(item.optString("zip"))) continue;
                File zip = pack.zip(type);
                if (zip.isFile()) return zip;
            }
        }
        return null;
    }

    // endregion

    // region Files

    private static File root() throws Exception {
        return new File(application().getFilesDir(), "morphe_packs");
    }

    private static File newFolder() throws Exception {
        File folder = new File(root(), "pack_" + System.currentTimeMillis());
        if (!folder.mkdirs()) throw new IOException("The folder can't be created");
        return folder;
    }

    /** The folders of packs only hold files. */
    private static void deleteFolder(File folder) {
        File[] files = folder.listFiles();
        if (files != null) {
            for (File file : files) file.delete();
        }
        folder.delete();
    }

    private static JSONObject readJson(File file) throws IOException, JSONException {
        if (file.length() > 1024 * 1024) throw new IOException("The description is too large");
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            copy(in, out);
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    private static void extract(ZipFile zip, ZipEntry entry, File target) throws IOException {
        try (InputStream in = zip.getInputStream(entry); OutputStream out = new FileOutputStream(target)) {
            copy(in, out);
        }
    }

    private static void copy(File source, File target) throws IOException {
        try (InputStream in = new FileInputStream(source); OutputStream out = new FileOutputStream(target)) {
            copy(in, out);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        for (int count; (count = in.read(buffer)) > 0; ) {
            total += count;
            if (total > MAX_FILE_SIZE) throw new IOException("The file is too large");
            out.write(buffer, 0, count);
        }
    }

    // endregion

    static void toast(String text) {
        MAIN.post(() -> {
            try {
                Toast.makeText(application(), text, Toast.LENGTH_LONG).show();
            } catch (Throwable t) {
                Log.e(TAG, text, t);
            }
        });
    }

    static String message(Throwable t) {
        Throwable cause = t instanceof java.lang.reflect.InvocationTargetException
                && t.getCause() != null ? t.getCause() : t;
        return cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }

    static void onMainThread(Runnable action) {
        MAIN.post(action);
    }

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    static Application application() throws Exception {
        Object application = Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null);
        if (application == null) throw new IllegalStateException("No application");
        return (Application) application;
    }
}
