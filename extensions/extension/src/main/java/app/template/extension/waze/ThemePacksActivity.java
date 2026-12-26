package app.template.extension.waze;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/** Lists the saved theme packs. Opened from the "Ursus patch settings" page. */
public final class ThemePacksActivity extends PatchPageActivity {
    private static final String TAG = ThemePacks.TAG;
    private static final int OPEN_FILE = 1;
    private static final int COPY_FILE = 2;
    private static final String COPY_FOLDER = "copy_folder";

    /**
     * Set when Waze creates its settings page, so when it is running. Android can stop Waze while
     * a file is chosen, and then starts only this page again. Waze can't use a pack in that state.
     */
    static volatile boolean wazeIsRunning;

    /** The folder of the pack that is copied to a chosen file. */
    private String copyFolder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) copyFolder = savedInstanceState.getString(COPY_FOLDER);
        // Reads files, so not on the main thread.
        refresh();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(COPY_FOLDER, copyFolder);
    }

    private void refresh() {
        ThemePacks.EXECUTOR.execute(() -> {
            List<ThemePacks.Pack> packs = ThemePacks.packs();
            runOnUiThread(() -> {
                if (!isDestroyed()) show(packs);
            });
        });
    }

    private void show(List<ThemePacks.Pack> packs) {
        content.removeAllViews();
        text("Saved themes", 24);
        text("Restoring a theme does not ask Waze's server, so your location does not matter. "
                + "To save a theme, open its page in Waze and tap Store theme.", 14);
        button(content, "Open a theme file", this::openFile);
        button(content, "Save the theme in use", this::savePackInUse);
        if (packs.isEmpty()) {
            text("No themes are saved in Waze yet. If you have reinstalled Waze, open your theme files "
                    + "from Download/Waze themes or your SD card. Older ones are in Download/Waze packs.", 16);
        }
        for (ThemePacks.Pack pack : packs) {
            text(pack.name(), 18);
            text(pack.contents() + ", saved " + DateFormat.getDateInstance()
                    .format(new Date(pack.description.optLong("saved"))), 14);
            LinearLayout buttons = new LinearLayout(this);
            content.addView(buttons);
            button(buttons, "Restore", () -> restore(pack));
            button(buttons, "Copy to...", () -> copyFile(pack));
            button(buttons, "Delete", () -> askToDelete(pack));
        }
    }

    private void restore(ThemePacks.Pack pack) {
        if (wazeIsRunning) {
            choose(pack);
        } else {
            ThemePacks.toast("Open Waze first, then come back here to restore the theme");
        }
    }

    /** Asks which items to use. Any of them can be left out. */
    private void choose(ThemePacks.Pack pack) {
        int count = ThemePacks.TYPES.length;
        String[] keys = new String[count];
        Spinner[] lists = new Spinner[count];
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(24), dp(8), dp(24), 0);
        for (int i = 0; i < count; i++) {
            List<JSONObject> items = pack.items(ThemePacks.TYPES[i]);
            if (items.isEmpty()) continue;
            TextView title = new TextView(this);
            title.setText(new String[]{"Car", "Mood", "Voice"}[i]);
            title.setPadding(0, dp(12), 0, 0);
            view.addView(title);
            lists[i] = new Spinner(this);
            lists[i].setAdapter(new ItemAdapter(pack, items));
            view.addView(lists[i]);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new AlertDialog.Builder(this)
                .setTitle(pack.name())
                .setView(scroll)
                .setPositiveButton("Restore", (dialog, button) -> {
                    boolean any = false;
                    for (int i = 0; i < count; i++) {
                        if (lists[i] == null) continue;
                        List<JSONObject> items = pack.items(ThemePacks.TYPES[i]);
                        int chosen = lists[i].getSelectedItemPosition();
                        keys[i] = chosen >= 0 && chosen < items.size()
                                ? items.get(chosen).optString("key") : null;
                        if (keys[i] != null) any = true;
                    }
                    if (any) ThemePacks.restore(pack, keys);
                    else ThemePacks.toast("Nothing was chosen, so nothing changed");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** The items of one type with their pictures, and after them the choice to change nothing. */
    private final class ItemAdapter extends BaseAdapter {
        private final List<JSONObject> items;
        private final Bitmap[] pictures;

        ItemAdapter(ThemePacks.Pack pack, List<JSONObject> items) {
            this.items = items;
            pictures = new Bitmap[items.size()];
            int size = dp(56);
            new Thread(() -> {
                for (int i = 0; i < pictures.length && !isDestroyed(); i++) {
                    int position = i;
                    Bitmap picture = ThemePacks.picture(pack, items.get(i), size);
                    if (picture == null) continue;
                    runOnUiThread(() -> {
                        pictures[position] = picture;
                        notifyDataSetChanged();
                    });
                }
            }).start();
        }

        
        public int getCount() {
            return items.size() + 1;
        }

        
        public Object getItem(int position) {
            return position < items.size() ? items.get(position) : null;
        }

        
        public long getItemId(int position) {
            return position;
        }

        
        public View getView(int position, View old, ViewGroup parent) {
            LinearLayout row = new LinearLayout(ThemePacksActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(4), dp(8), dp(4));
            ImageView picture = new ImageView(ThemePacksActivity.this);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (position < items.size()) picture.setImageBitmap(pictures[position]);
            row.addView(picture, new LinearLayout.LayoutParams(dp(56), dp(56)));
            TextView label = new TextView(ThemePacksActivity.this);
            label.setText(position < items.size()
                    ? ThemePacks.label(items.get(position)) : "Keep the one in use");
            label.setTextSize(16);
            label.setPadding(dp(12), 0, 0, 0);
            row.addView(label);
            return row;
        }
    }

    private void savePackInUse() {
        if (!wazeIsRunning) {
            ThemePacks.toast("Open Waze first, then come back here to save the theme");
            return;
        }
        String[] keys;
        try {
            keys = WazeTypes.keysInUse();
        } catch (Throwable t) {
            Log.e(TAG, "Could not find the theme in use", t);
            ThemePacks.toast("Could not find the theme in use: " + ThemePacks.message(t));
            return;
        }
        if (keys[0] == null && keys[1] == null && keys[2] == null) {
            ThemePacks.toast("No theme is in use");
            return;
        }
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText("My theme");
        new AlertDialog.Builder(this)
                .setTitle("Name of the theme")
                .setView(name)
                .setPositiveButton("Save", (dialog, button) -> {
                    String chosen = name.getText().toString().trim();
                    ThemePacks.save(chosen.isEmpty() ? "My theme" : chosen, keys, this::refresh);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void askToDelete(ThemePacks.Pack pack) {
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + pack.name() + "\"?")
                .setMessage("Waze then checks your location for this theme again. "
                        + "The file in the Download folder is kept.")
                .setPositiveButton("Delete", (dialog, button) -> {
                    ThemePacks.EXECUTOR.execute(() -> ThemePacks.delete(pack));
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void openFile() {
        // Some file apps don't know the type of a ZIP file, so all files can be chosen.
        start(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN_FILE);
    }

    private void copyFile(ThemePacks.Pack pack) {
        copyFolder = pack.folder.getName();
        start(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, ThemePacks.fileName(pack)), COPY_FILE);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri file = data.getData();
        String folder = copyFolder;
        ThemePacks.EXECUTOR.execute(() -> {
            try {
                if (request == OPEN_FILE) {
                    ThemePacks.Pack pack = ThemePacks.importPack(file);
                    ThemePacks.toast("Added \"" + pack.name() + "\". Tap Restore to use it.");
                    refresh();
                } else if (request == COPY_FILE) {
                    for (ThemePacks.Pack pack : ThemePacks.packs()) {
                        if (!pack.folder.getName().equals(folder)) continue;
                        ThemePacks.export(pack, file);
                        ThemePacks.toast("Copied \"" + pack.name() + "\"");
                        return;
                    }
                    ThemePacks.toast("The theme is no longer saved");
                }
            } catch (Throwable t) {
                Log.e(TAG, "Could not use the file", t);
                ThemePacks.toast("Could not use the file: " + ThemePacks.message(t));
            }
        });
    }
}
