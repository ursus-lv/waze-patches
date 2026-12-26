package app.template.extension.waze;

import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

import java.util.LinkedHashMap;
import java.util.Map;

import app.template.extension.waze.MapStyles.Theme;

/**
 * A list with the color and the width of the main things on the map, and a sample map that shows
 * them. The other values can only be changed in the JSON file. Opened from {@link MapStylesActivity}.
 */
public final class MapStyleEditorActivity extends PatchPageActivity {
    /** The name of a {@link Theme}. */
    static final String THEME = "theme";

    /** The name on the page, the base color, and the object that has the widths. */
    private static final String[][] ITEMS = {
            {"Map background", "map_background", null},
            {"Cities", "cities", null},
            {"Parks", "parks", null},
            {"Lakes and sea", "lakes", null},
            {"Rivers", "rivers", null},
            {"Parking lots", "parking_lots", null},
            {"Route", "navigation", "routes/navigation"},
            {"Freeways", "freeways", "roads/freeways"},
            {"Highways", "highways", "roads/highways"},
            {"Ramps", "ramps", "roads/ramps"},
            {"Primary streets", "primary", "roads/primary"},
            {"Secondary streets", "secondary", "roads/secondary"},
            {"Streets", "street", "roads/street"},
            {"Narrow streets", "alleys", "roads/alleys"},
            {"Private roads", "private", "roads/private"},
            {"Parking lot roads", "parking", "roads/parking"},
            {"Off-road trails", "trails4x4", "roads/trails4x4"},
            {"Pedestrian streets", "pedestrian", "roads/pedestrian"},
            {"Walkways", "walkway", "roads/walkway"},
            {"Trails", "trails", "roads/trails"},
            {"Railroads", "railroads", "roads/railroads"},
            {"Ferries", "ferry_stroke", "roads/ferry"},
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updatePreview = this::updatePreview;
    private Theme theme;
    private Map<String, String> originals;
    private Map<String, String> savedChanges;
    private Map<String, String> changes;
    private MapStylePreview preview;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        theme = Theme.valueOf(getIntent().getStringExtra(THEME));
        // Android 16 no longer calls onBackPressed.
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::leave);
        }
        try {
            savedChanges = MapStyles.changes(this, theme);
            originals = MapStyles.values(this, theme, new LinkedHashMap<>());
            @SuppressWarnings("unchecked")
            Map<String, String> kept = (Map<String, String>) getLastNonConfigurationInstance();
            changes = kept != null ? kept : new LinkedHashMap<>(savedChanges);
            preview = new MapStylePreview(this, MapStyles.values(this, theme, changes));
        } catch (Exception e) {
            Log.e(MapStyles.TAG, "Could not open the editor", e);
            ThemePacks.toast("Could not open the style. " + ThemePacks.message(e));
            finish();
            return;
        }
        showTop();
        showItems();
        preview.setOnClickListener(view -> {
            preview.nextStep();
            // Leaves a field first, so that it can't change a width of the new step.
            showItems();
        });
    }

    /** Keeps the changes when the phone is turned. */
    @Override
    public Object onRetainNonConfigurationInstance() {
        return changes;
    }

    private void showTop() {
        top.setPadding(dp(20), dp(12), dp(20), dp(12));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(12));
        row.addView(label(theme.title, 22, textColor, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(iconButton("Save", PatchIcon.SAVE, 0xFF0075E3, 0xFFFFFFFF, this::save));
        top.addView(row);
        top.addView(preview);
    }

    private void showItems() {
        content.removeAllViews();
        content.setPadding(dp(20), 0, dp(20), dp(20));
        content.addView(label("Colors are for all zoom steps. Widths are for the step on the map. "
                + "Tap the map for the next step.", 14, faintColor, false));
        LinearLayout card = card();
        for (String[] item : ITEMS) {
            if (originals.containsKey(item[1])) addRow(card, item);
        }
    }

    private void addRow(LinearLayout card, String[] item) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = label(item[0], 15, textColor, false);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        View sample = new View(this);
        String color = inUse(item[1]);
        colorSample(sample, color);
        row.addView(sample, new LinearLayout.LayoutParams(dp(24), dp(24)));
        EditText colorField = field(item[0] + " color", color, 104);
        colorField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        row.addView(colorField);
        onEdit(colorField, item[2], text -> {
            String value = MapStyleColors.check(item[0], text.startsWith("#") ? text : "#" + text);
            colorSample(sample, value);
            change(item[1], value);
        });

        String width = item[2] == null ? null : preview.keyInUse(item[2], "width");
        if (width == null) {
            row.addView(new View(this), new LinearLayout.LayoutParams(dp(56), 1));
        } else {
            EditText widthField = field(item[0] + " width", inUse(width), 56);
            widthField.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            row.addView(widthField);
            onEdit(widthField, item[2],
                    text -> change(width, MapStyleObjects.checkWidth(item[0], Double.valueOf(text))));
        }
        card.addView(row);
    }

    private EditText field(String name, String value, int width) {
        EditText field = new EditText(this);
        field.setText(value);
        field.setTextSize(14);
        field.setTextColor(textColor);
        field.setSingleLine();
        field.setGravity(Gravity.CENTER);
        field.setSelectAllOnFocus(true);
        field.setContentDescription(name);
        field.setMinimumHeight(dp(48));
        field.setLayoutParams(new LinearLayout.LayoutParams(dp(width),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return field;
    }

    private void colorSample(View view, String color) {
        GradientDrawable shape = shape(MapStyleColors.toInt(color), 6);
        // Some colors are almost the one of the card.
        shape.setStroke(dp(1), faintColor & 0x00FFFFFF | 0x55000000);
        view.setBackground(shape);
    }

    private interface Edit {
        /** Throws IllegalArgumentException if the text can't be used. */
        void use(String text);
    }

    private void onEdit(EditText field, String object, Edit edit) {
        field.setOnFocusChangeListener((view, focused) -> {
            if (focused && object != null) preview.showRoad(object);
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void afterTextChanged(Editable text) {
                try {
                    edit.use(text.toString().trim());
                    field.setError(null);
                } catch (IllegalArgumentException e) {
                    // The last value that could be used stays.
                    field.setError(object == null || field.getText().toString().contains("#")
                            ? "Such as #BEF2C9" : "Can't be used");
                }
            }

            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }
        });
    }

    private String inUse(String key) {
        String changed = changes.get(key);
        return changed != null ? changed : originals.get(key);
    }

    private void change(String key, String value) {
        if (value.equals(originals.get(key))) changes.remove(key);
        else changes.put(key, value);
        // Waze's scripts are read again, so not for each letter.
        handler.removeCallbacks(updatePreview);
        handler.postDelayed(updatePreview, 300);
    }

    private void updatePreview() {
        Map<String, String> current = new LinkedHashMap<>(changes);
        new Thread(() -> {
            try {
                Map<String, String> values = MapStyles.values(this, theme, current);
                runOnUiThread(() -> {
                    if (current.equals(changes)) preview.setValues(values);
                });
            } catch (Exception e) {
                Log.e(MapStyles.TAG, "Could not update the sample map", e);
            }
        }).start();
    }

    private void save() {
        if (changes.equals(savedChanges)) {
            finish();
            return;
        }
        try {
            MapStyles.save(this, theme, changes);
            setResult(RESULT_OK);
            finish();
        } catch (Exception e) {
            Log.e(MapStyles.TAG, "Could not save the style", e);
            ThemePacks.toast("Nothing was changed. " + ThemePacks.message(e));
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        leave();
    }

    private void leave() {
        if (changes == null || changes.equals(savedChanges)) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Save the changes?")
                .setPositiveButton("Save", (dialog, button) -> save())
                .setNegativeButton("Discard", (dialog, button) -> finish())
                .show();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(updatePreview);
        super.onDestroy();
    }
}
