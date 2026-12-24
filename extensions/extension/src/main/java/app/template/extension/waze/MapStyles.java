package app.template.extension.waze;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Changes the colors of Waze's map.
 *
 * Waze copies its map styles from the APK to its own folder after an installation or update, and
 * reads them from there. This class writes the changed colors to that copy. The originals are
 * always read from the APK, so they are never lost.
 *
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class MapStyles {
    static final String TAG = "MapStyles";

    private static final String PREFERENCES = "morphe_map_styles";
    private static final String ASSETS = "res/skins/default/";
    /** In the folder of the app's data. */
    private static final String FOLDER = "waze/skins/default/";
    /** Waze's server can make Waze use a second set of the same styles, in this folder. */
    private static final String EXPERIMENT = "experiment/";
    private static final int MAX_FILE_SIZE = 1024 * 1024;

    enum Theme {
        LIGHT("Light", "light", "skin_values.day.lua"),
        DARK("Dark", "dark", "skin_values.night.lua"),
        EDITORS_LIGHT("Map editors, light", "editors-light", "skin_values.editor.day.lua"),
        EDITORS_DARK("Map editors, dark", "editors-dark", "skin_values.editor.night.lua");

        final String title;
        /** The name of the JSON file, and of the saved changes. */
        final String id;
        private final String file;

        Theme(String title, String id, String file) {
            this.title = title;
            this.id = id;
            this.file = file;
        }
    }

    private MapStyles() {
    }

    /**
     * Called by the patch when Waze starts, after Waze has copied its files and before the map
     * reads them.
     */
    public static void applyAtStart() {
        try {
            Context context = PatchSettings.application();
            for (Theme theme : Theme.values()) {
                try {
                    // Also without changes, in case the originals could not be written at a reset.
                    writeStyles(context, theme, changes(context, theme));
                } catch (Throwable t) {
                    Log.e(TAG, "Could not change the map style " + theme.id, t);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Could not change the map styles", t);
        }
    }

    static int changeCount(Context context, Theme theme) {
        try {
            return changes(context, theme).size();
        } catch (JSONException e) {
            Log.e(TAG, "Could not read the changes of " + theme.id, e);
            return 0;
        }
    }

    /** Saves the colors in use to a file that can be edited. */
    static void exportColors(Context context, Theme theme, Uri target) throws Exception {
        Map<String, String> colors = originalColors(context, theme);
        colors.putAll(changes(context, theme));
        byte[] json = (toJson(colors).toString(2) + "\n").getBytes(StandardCharsets.UTF_8);
        try (OutputStream output = context.getContentResolver().openOutputStream(target, "wt")) {
            if (output == null) throw new FileNotFoundException("The file can't be written");
            output.write(json);
        }
    }

    /**
     * Uses the colors of a file. Colors that the file leaves out are the original ones.
     * Returns the number of colors that differ from the original ones.
     */
    static int importColors(Context context, Theme theme, Uri source) throws Exception {
        String text;
        try (InputStream input = context.getContentResolver().openInputStream(source)) {
            if (input == null) throw new FileNotFoundException("The file can't be read");
            text = new String(readAll(input), StandardCharsets.UTF_8);
        }
        // Some editors on Windows add a byte order mark.
        if (text.startsWith("\uFEFF")) text = text.substring(1);

        Map<String, String> originals = originalColors(context, theme);
        Map<String, String> changes = new LinkedHashMap<>();
        JSONObject json;
        try {
            json = new JSONObject(text);
        } catch (JSONException e) {
            throw new IllegalArgumentException("It is not a valid JSON file. " + e.getMessage());
        }
        for (Iterator<String> names = json.keys(); names.hasNext(); ) {
            String name = names.next();
            String original = originals.get(name);
            if (original == null) {
                throw new IllegalArgumentException("Waze has no map color \"" + name + "\"");
            }
            String color = MapStyleColors.check(name, json.get(name));
            // Only the changes are kept, so the second set of styles keeps its own other colors.
            if (!color.equals(original)) changes.put(name, color);
        }
        save(context, theme, changes);
        return changes.size();
    }

    static void reset(Context context, Theme theme) throws Exception {
        save(context, theme, new LinkedHashMap<>());
    }

    private static void save(Context context, Theme theme, Map<String, String> changes)
            throws Exception {
        SharedPreferences.Editor editor = preferences(context).edit();
        if (changes.isEmpty()) {
            editor.remove(theme.id);
        } else {
            editor.putString(theme.id, toJson(changes).toString());
        }
        // Written at once, because the restart stops the app before a write in the background is done.
        if (!editor.commit()) throw new IOException("The colors could not be saved");
        try {
            writeStyles(context, theme, changes);
        } catch (IOException e) {
            // Tried again when Waze starts.
            Log.e(TAG, "Could not write the map style " + theme.id, e);
        }
    }

    private static Map<String, String> changes(Context context, Theme theme) throws JSONException {
        Map<String, String> changes = new LinkedHashMap<>();
        String saved = preferences(context).getString(theme.id, null);
        if (saved == null) return changes;
        JSONObject json = new JSONObject(saved);
        for (Iterator<String> names = json.keys(); names.hasNext(); ) {
            String name = names.next();
            changes.put(name, json.getString(name));
        }
        return changes;
    }

    /** The second set has a few more colors than the first one. */
    private static Map<String, String> originalColors(Context context, Theme theme)
            throws IOException {
        Map<String, String> colors = MapStyleColors.read(original(context, theme.file));
        MapStyleColors.read(original(context, EXPERIMENT + theme.file)).forEach(colors::putIfAbsent);
        return colors;
    }

    private static void writeStyles(Context context, Theme theme, Map<String, String> changes)
            throws IOException {
        File folder = new File(context.getFilesDir().getParentFile(), FOLDER);
        for (String file : new String[]{theme.file, EXPERIMENT + theme.file}) {
            byte[] style = MapStyleColors.write(original(context, file), changes)
                    .getBytes(StandardCharsets.UTF_8);
            replace(new File(folder, file), style);
        }
    }

    /** Never leaves a file that is only partly written, because Waze could not draw its map then. */
    private static void replace(File file, byte[] content) throws IOException {
        if (file.length() == content.length) {
            try (InputStream input = new FileInputStream(file)) {
                if (Arrays.equals(readAll(input), content)) return;
            }
        }
        File folder = file.getParentFile();
        if (folder == null || !folder.isDirectory()) {
            throw new FileNotFoundException("Waze has not copied its map styles yet");
        }
        File temporary = new File(folder, file.getName() + ".new");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(content);
                output.getFD().sync();
            }
            if (!temporary.renameTo(file)) throw new IOException("The map style can't be replaced");
        } finally {
            // Only still there if the step above failed.
            temporary.delete();
        }
    }

    private static String original(Context context, String file) throws IOException {
        try (InputStream input = context.getAssets().open(ASSETS + file)) {
            return new String(readAll(input), StandardCharsets.UTF_8);
        }
    }

    private static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        for (int count; (count = input.read(buffer)) > 0; ) {
            output.write(buffer, 0, count);
            if (output.size() > MAX_FILE_SIZE) throw new IOException("The file is too large");
        }
        return output.toByteArray();
    }

    private static JSONObject toJson(Map<String, String> colors) throws JSONException {
        JSONObject json = new JSONObject();
        for (Map.Entry<String, String> color : colors.entrySet()) {
            json.put(color.getKey(), color.getValue());
        }
        return json;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
