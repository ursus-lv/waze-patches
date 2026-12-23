package app.template.extension.waze;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/** Lists the saved theme packs. Opened from the "Patch settings" page. */
public final class ThemePacksActivity extends Activity {
    private static final String TAG = ThemePacks.TAG;
    private static final int OPEN_FILE = 1;
    private static final int COPY_FILE = 2;
    private static final String COPY_FOLDER = "copy_folder";

    /**
     * Set when Waze creates its settings page, so when it is running. Android can stop Waze while
     * a file is chosen, and then starts only this page again. Waze can't use a pack in that state.
     */
    static volatile boolean wazeIsRunning;

    private LinearLayout content;
    /** The folder of the pack that is copied to a chosen file. */
    private String copyFolder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(android.R.style.Theme_DeviceDefault_DayNight);
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (savedInstanceState != null) copyFolder = savedInstanceState.getString(COPY_FOLDER);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        content.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        // Android 15 and later draw the page behind the system bars.
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(scroll);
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
        text("Saved packs", 24);
        text("Restoring a pack does not ask Waze's server, so your location does not matter. "
                + "To save a pack, open its page in Waze and tap Save.", 14);
        button(content, "Open a pack file", this::openFile);
        button(content, "Save the pack in use", this::savePackInUse);
        if (packs.isEmpty()) {
            text("No packs are saved in Waze yet. If you have reinstalled Waze, open your pack files "
                    + "from Download/Waze packs or your SD card.", 16);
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
            ThemePacks.restore(pack);
        } else {
            ThemePacks.toast("Open Waze first, then come back here to restore the pack");
        }
    }

    private void savePackInUse() {
        if (!wazeIsRunning) {
            ThemePacks.toast("Open Waze first, then come back here to save the pack");
            return;
        }
        String[] keys;
        try {
            keys = WazeTypes.keysInUse();
        } catch (Throwable t) {
            Log.e(TAG, "Could not find the pack in use", t);
            ThemePacks.toast("Could not find the pack in use: " + ThemePacks.message(t));
            return;
        }
        if (keys[0] == null && keys[1] == null && keys[2] == null) {
            ThemePacks.toast("No pack is in use");
            return;
        }
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText("My pack");
        new AlertDialog.Builder(this)
                .setTitle("Name of the pack")
                .setView(name)
                .setPositiveButton("Save", (dialog, button) -> {
                    String chosen = name.getText().toString().trim();
                    ThemePacks.save(chosen.isEmpty() ? "My pack" : chosen, keys, this::refresh);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void askToDelete(ThemePacks.Pack pack) {
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + pack.name() + "\"?")
                .setMessage("Waze then checks your location for this pack again. "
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

    private void start(Intent intent, int request) {
        try {
            startActivityForResult(intent, request);
        } catch (ActivityNotFoundException e) {
            ThemePacks.toast("This phone has no app to choose a file");
        }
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
                    ThemePacks.toast("The pack is no longer saved");
                }
            } catch (Throwable t) {
                Log.e(TAG, "Could not use the file", t);
                ThemePacks.toast("Could not use the file: " + ThemePacks.message(t));
            }
        });
    }

    private void text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setPadding(0, dp(size > 14 ? 16 : 2), 0, dp(4));
        content.addView(view);
    }

    private void button(ViewGroup parent, String label, Runnable action) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setOnClickListener(clicked -> action.run());
        boolean inRow = parent != content;
        parent.addView(view, new LinearLayout.LayoutParams(
                inRow ? 0 : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, inRow ? 1 : 0));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
