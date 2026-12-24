package app.template.extension.waze;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.List;

/**
 * The "Save" button on Waze's theme pages, which are web pages.
 *
 * The page only tells Waze which items are selected when its own button, which uses them, is tapped.
 * So after a tap on Save, the next tap on that button saves the items instead of using them. If
 * they are in use already, they are saved at once.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class ThemePackSaveButton {
    private static final String TAG = ThemePacks.TAG;

    private static WeakReference<FrameLayout> currentView = new WeakReference<>(null);
    private static WeakReference<Object> currentFragment = new WeakReference<>(null);

    /** The button, to show what a tap on it does. */
    private static WeakReference<TextView> currentButton = new WeakReference<>(null);

    /** The items that were selected on one page, by one or more taps on its button. */
    private static String[] collected;
    private static String collectedPage;
    /** Whether some of them are in use, but not saved. */
    private static boolean unsaved;
    /** Whether to save the next selection instead of using it. Read on the thread of the page. */
    private static volatile boolean waiting;

    private ThemePackSaveButton() {
    }

    /** Called by the patch with the view that shows the theme pages, when Waze creates it. */
    public static void add(FrameLayout webView, Object fragment) {
        try {
            currentView = new WeakReference<>(webView);
            currentFragment = new WeakReference<>(fragment);
            collected = null;
            unsaved = false;
            waiting = false;

            Context context = webView.getContext();
            TextView button = new TextView(context);
            button.setTextColor(Color.WHITE);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            button.setGravity(Gravity.CENTER);
            button.setMinHeight(dp(context, 48));
            button.setPadding(dp(context, 20), 0, dp(context, 20), 0);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(0xFF0075E3);
            shape.setCornerRadius(dp(context, 24));
            button.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x40FFFFFF), shape, null));
            // Keeps the button above the page, also if Waze adds the page later.
            button.setElevation(dp(context, 6));
            button.setOnClickListener(view -> onClick());

            FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            int margin = dp(context, 12);
            layout.setMargins(margin, margin, margin, margin);
            webView.addView(button, layout);
            currentButton = new WeakReference<>(button);
            setWaiting(false);
        } catch (Throwable t) {
            Log.e(TAG, "Could not add the Save button", t);
        }
    }

    /**
     * Called by the patch with the request of the page to use or stop using items.
     * Returns whether the items are saved instead, so Waze must ignore the request.
     */
    public static boolean onSelection(Object request) {
        try {
            if (request == null) return false;
            List<?> actions = (List<?>) WazeTypes.call(request, "getActions");
            if (actions == null) return false;
            String[] keys = new String[ThemePacks.TYPES.length];
            boolean any = false;
            for (Object action : actions) {
                if (!"SELECT".equals(((Enum<?>) WazeTypes.call(action, "getOperation")).name())) continue;
                String key = (String) WazeTypes.call(action, "getAssetId");
                if (key == null || key.isEmpty() || key.equals("EMPTY")) continue;
                // CAR, MOOD and VOICE, in the order of ThemePacks.TYPES.
                keys[((Enum<?>) WazeTypes.call(action, "getType")).ordinal()] = key;
                any = true;
            }
            if (!any) return false;
            boolean saveOnly = waiting;
            waiting = false;
            // A page can call Waze on another thread.
            ThemePacks.onMainThread(() -> {
                setWaiting(false);
                collect(keys);
                if (saveOnly) save();
                else unsaved = true;
            });
            return saveOnly;
        } catch (Throwable t) {
            Log.e(TAG, "Could not read the selected items", t);
            return false;
        }
    }

    private static void onClick() {
        if (waiting) {
            setWaiting(false);
        } else if (unsaved && collected != null && collectedPage.equals(page())) {
            save();
        } else {
            setWaiting(true);
            ThemePacks.toast("Select the items and tap the page's own button. "
                    + "They will be saved, not applied.");
        }
    }

    private static void setWaiting(boolean value) {
        waiting = value;
        TextView button = currentButton.get();
        if (button != null) button.setText(value ? "Cancel save" : "Save");
    }

    /** Adds to the items that were selected on the same page before. */
    private static void collect(String[] keys) {
        String page = page();
        String[] all = collected != null && collectedPage.equals(page)
                ? collected.clone() : new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] != null) all[i] = keys[i];
        }
        collected = all;
        collectedPage = page;
    }

    private static void save() {
        unsaved = false;
        ThemePacks.save(title(), collected, null);
    }

    /** The address or the title changes if the page goes from one pack to another. */
    private static String page() {
        WebView webView = findWebView(currentView.get());
        return title() + "\n" + (webView == null ? "" : webView.getUrl());
    }

    private static WebView findWebView(View view) {
        if (view instanceof WebView) return (WebView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                WebView found = findWebView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The title that Waze shows above the page. */
    private static String title() {
        try {
            Method viewModel = currentFragment.get().getClass().getDeclaredMethod("x");
            viewModel.setAccessible(true);
            Object state = WazeTypes.call(viewModel.invoke(currentFragment.get()), "h");
            Object header = WazeTypes.call(WazeTypes.call(state, "d"), "d");
            String title = header == null ? null : (String) WazeTypes.call(header, "b");
            if (title != null && !title.trim().isEmpty()) return title.trim();
        } catch (Throwable t) {
            Log.w(TAG, "Could not read the title of the page", t);
        }
        return "Waze pack";
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
