package app.template.extension.waze;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.LinearLayout;

import app.template.extension.waze.MapStyles.Theme;

/** Exports and imports the colors, widths and labels of the map. Opened from the "Ursus patch settings" page. */
public final class MapStylesActivity extends PatchPageActivity {
    private static final int IMPORT = 1;
    private static final int EXPORT = 2;
    private static final String CHOSEN_THEME = "chosen_theme";

    /** The theme that a file is chosen for. Android can restart this page in the meantime. */
    private Theme chosenTheme = Theme.LIGHT;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            chosenTheme = Theme.values()[savedInstanceState.getInt(CHOSEN_THEME)];
        }
        show();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(CHOSEN_THEME, chosenTheme.ordinal());
    }

    private void show() {
        content.removeAllViews();
        text("Map styles", 24);
        text("Export a map style, change it in a text editor, then import the file again. Colors are "
                + "written as #RRGGBB, or #RRGGBBAA with transparency. After the base colors come the "
                + "details of roads, areas, routes and labels. Their numbers are zoom steps: 0 is "
                + "close up, and a higher number is further out. "
                + "Waze has to restart to show a change.", 14);
        for (Theme theme : Theme.values()) {
            int changes = MapStyles.changeCount(this, theme);
            text(theme.title, 18);
            text(changes == 0 ? "Original style" : count(changes) + " changed", 14);
            LinearLayout buttons = new LinearLayout(this);
            content.addView(buttons);
            button(buttons, "Import", () -> importFile(theme));
            button(buttons, "Export", () -> exportFile(theme));
            button(buttons, "Reset", () -> reset(theme));
        }
    }

    private void importFile(Theme theme) {
        chosenTheme = theme;
        // Some file apps don't know the type of a JSON file, so all files can be chosen.
        start(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), IMPORT);
    }

    private void exportFile(Theme theme) {
        chosenTheme = theme;
        start(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, theme.id + ".json"), EXPORT);
    }

    private void reset(Theme theme) {
        if (MapStyles.changeCount(this, theme) == 0) {
            ThemePacks.toast("\"" + theme.title + "\" is already the original style");
            return;
        }
        run(() -> {
            MapStyles.reset(this, theme);
            changed("\"" + theme.title + "\" is the original style again.");
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri file = data.getData();
        Theme theme = chosenTheme;
        if (request == IMPORT) {
            run(() -> {
                boolean wasChanged = MapStyles.changeCount(this, theme) > 0;
                int changes = MapStyles.importStyle(this, theme, file);
                if (changes == 0 && !wasChanged) {
                    ThemePacks.toast("The file has the original values, so nothing changes");
                } else {
                    changed("\"" + theme.title + "\" now has " + count(changes) + " changed.");
                }
            });
        } else if (request == EXPORT) {
            run(() -> {
                MapStyles.exportStyle(this, theme, file);
                ThemePacks.toast("Exported \"" + theme.title + "\"");
            });
        }
    }

    private void changed(String message) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            show();
            PatchSettings.askToRestart(this, message);
        });
    }

    private interface Action {
        void run() throws Exception;
    }

    /** Reads and writes files, so not on the main thread. */
    private void run(Action action) {
        ThemePacks.EXECUTOR.execute(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                Log.e(MapStyles.TAG, "Could not change the map style", t);
                ThemePacks.toast("Nothing was changed. " + ThemePacks.message(t));
            }
        });
    }

    private static String count(int values) {
        return values == 1 ? "1 value" : values + " values";
    }
}
