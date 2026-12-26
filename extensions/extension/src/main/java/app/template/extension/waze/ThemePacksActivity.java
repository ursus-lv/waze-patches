package app.template.extension.waze;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    /** Counts how often the list was shown. */
    private volatile int shownList;

    private int cardColor;
    private int tileColor;
    private int textColor;
    private int faintColor;
    private int deleteColor;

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
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        cardColor = dark ? 0xFF24272C : 0xFFFFFFFF;
        tileColor = dark ? 0xFF32363D : 0xFFEEF1F5;
        textColor = dark ? 0xFFF1F3F5 : 0xFF1B1D21;
        faintColor = dark ? 0xFFA9B0BA : 0xFF5C6470;
        deleteColor = dark ? 0xFFFF8A80 : 0xFFC62828;
        colorPage(dark ? 0xFF141619 : 0xFFF3F5F8, dark);

        content.removeAllViews();
        content.addView(label("Saved themes", 26, textColor, true));
        TextView help = label("Restore a theme from any location. To save one, open it in Waze and tap "
                + "Store theme.", 14, faintColor, false);
        help.setPadding(0, dp(4), 0, dp(16));
        content.addView(help);

        LinearLayout actions = new LinearLayout(this);
        actions.addView(iconButton("Open file", PatchIcon.FOLDER, cardColor, textColor, this::openFile),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout.LayoutParams second =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        second.setMarginStart(dp(8));
        actions.addView(iconButton("Save current", PatchIcon.ADD, cardColor, textColor,
                this::savePackInUse), second);
        content.addView(actions);

        if (packs.isEmpty()) {
            LinearLayout card = card();
            card.addView(label("No saved themes yet", 18, textColor, true));
            TextView hint = label("If you have reinstalled Waze, open your theme files from "
                    + "Download/Waze themes or your SD card. Older ones are in Download/Waze packs.",
                    14, faintColor, false);
            hint.setPadding(0, dp(4), 0, 0);
            card.addView(hint);
        }
        Map<ImageView, Runnable> pictures = new LinkedHashMap<>();
        for (ThemePacks.Pack pack : packs) addCard(pack, pictures);
        loadPictures(pictures);
    }

    private void colorPage(int color, boolean dark) {
        ScrollView page = (ScrollView) content.getParent();
        page.setBackgroundColor(color);
        // The list is also visible behind the system bars.
        page.setClipToPadding(false);
        // Android 15 and later ignore these colors, and show the page there.
        getWindow().setStatusBarColor(color);
        getWindow().setNavigationBarColor(color);
        // Dark icons on a light page.
        View window = getWindow().getDecorView();
        int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int flags = window.getSystemUiVisibility();
        window.setSystemUiVisibility(dark ? flags & ~light : flags | light);
    }

    private void addCard(ThemePacks.Pack pack, Map<ImageView, Runnable> pictures) {
        LinearLayout card = card();
        card.addView(label(pack.name(), 18, textColor, true));
        TextView details = label(capitalize(pack.contents()) + " \u00B7 " + DateFormat.getDateInstance()
                .format(new Date(pack.description.optLong("saved"))), 14, faintColor, false);
        details.setPadding(0, dp(2), 0, dp(12));
        card.addView(details);

        LinearLayout row = new LinearLayout(this);
        for (String type : ThemePacks.TYPES) {
            List<JSONObject> items = pack.items(type);
            if (items.isEmpty()) continue;
            ImageView picture = new ImageView(this);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            picture.setPadding(dp(8), dp(8), dp(8), dp(8));
            picture.setBackground(shape(tileColor, 12));
            picture.setContentDescription(ThemePacks.label(items.get(0)));
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(dp(72), dp(72));
            layout.setMarginEnd(dp(8));
            row.addView(picture, layout);
            int size = dp(56);
            pictures.put(picture, () -> {
                Bitmap bitmap = ThemePacks.picture(pack, items.get(0), size);
                runOnUiThread(() -> {
                    if (bitmap == null) picture.setVisibility(View.GONE);
                    else picture.setImageBitmap(bitmap);
                });
            });
        }
        card.addView(row);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, dp(16), 0, 0);
        buttons.addView(iconButton("Restore", PatchIcon.RESTORE, 0xFF0075E3, 0xFFFFFFFF,
                        () -> restore(pack)),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        buttons.addView(smallButton("Copy to...", PatchIcon.COPY_TO, textColor, () -> copyFile(pack)));
        buttons.addView(smallButton("Delete", PatchIcon.DELETE, deleteColor, () -> askToDelete(pack)));
        card.addView(buttons);
    }

    /** Reads the pictures one after another, and stops when the page shows a newer list. */
    private void loadPictures(Map<ImageView, Runnable> pictures) {
        int list = ++shownList;
        new Thread(() -> {
            for (Runnable picture : pictures.values()) {
                if (isDestroyed() || list != shownList) return;
                picture.run();
            }
        }).start();
    }

    private static String capitalize(String value) {
        return value.isEmpty() ? value : Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(shape(cardColor, 16));
        card.setElevation(dp(1));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        layout.topMargin = dp(12);
        content.addView(card, layout);
        return card;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private View iconButton(String name, String icon, int background, int color, Runnable action) {
        TextView label = label(name, 15, color, true);
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(
                new PatchIcon(icon, color, dp(20)), null, null, null);
        label.setCompoundDrawablePadding(dp(8));
        label.setGravity(Gravity.CENTER_VERTICAL);
        // The outer view keeps the icon next to the text, in the middle of the button.
        LinearLayout button = new LinearLayout(this);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.addView(label);
        button.setBackground(ripple(background, color, 24));
        button.setOnClickListener(view -> action.run());
        button.setAccessibilityDelegate(new ButtonRole());
        return button;
    }

    /** Only an icon. A long press shows its name. */
    private View smallButton(String name, String icon, int color, Runnable action) {
        ImageButton button = new ImageButton(this);
        button.setImageDrawable(new PatchIcon(icon, color, dp(22)));
        button.setBackground(ripple(tileColor, color, 24));
        button.setPadding(0, 0, 0, 0);
        button.setContentDescription(name);
        if (Build.VERSION.SDK_INT >= 26) button.setTooltipText(name);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(dp(48), dp(48));
        layout.setMarginStart(dp(8));
        layout.gravity = Gravity.CENTER_VERTICAL;
        button.setLayoutParams(layout);
        return button;
    }

    /** Lets a screen reader say that the view is a button. */
    private static final class ButtonRole extends View.AccessibilityDelegate {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName(Button.class.getName());
        }
    }

    private Drawable ripple(int background, int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(color & 0x00FFFFFF | 0x33000000),
                shape(background, radius), null);
    }

    private Drawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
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
            TextView title = label(new String[]{"Car", "Mood", "Voice"}[i], 14, faintColor, false);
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

        @Override
        public int getCount() {
            return items.size() + 1;
        }

        @Override
        public Object getItem(int position) {
            return position < items.size() ? items.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View old, ViewGroup parent) {
            LinearLayout row = new LinearLayout(ThemePacksActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(4), dp(8), dp(4));
            ImageView picture = new ImageView(ThemePacksActivity.this);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (position < items.size()) picture.setImageBitmap(pictures[position]);
            row.addView(picture, new LinearLayout.LayoutParams(dp(56), dp(56)));
            TextView label = label(position < items.size()
                    ? ThemePacks.label(items.get(position)) : "Keep the one in use", 16, textColor, false);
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
