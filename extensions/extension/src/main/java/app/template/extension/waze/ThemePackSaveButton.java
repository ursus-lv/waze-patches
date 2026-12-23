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
 * Waze only learns which items a pack has when the button of the page that uses the pack is tapped.
 * So the pack is saved at once if that was done already, and otherwise as soon as it is done.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class ThemePackSaveButton {
    private static final String TAG = ThemePacks.TAG;

    private static WeakReference<FrameLayout> currentView = new WeakReference<>(null);
    private static WeakReference<Object> currentFragment = new WeakReference<>(null);

    /** The items that were selected last, and the address of the page on which that was done. */
    private static String[] selected;
    private static String selectedPage;
    /** Whether to save the next pack that is selected. */
    private static boolean waiting;

    private ThemePackSaveButton() {
    }

    /** Called by the patch with the view that shows the theme pages, when Waze creates it. */
    public static void add(FrameLayout webView, Object fragment) {
        try {
            currentView = new WeakReference<>(webView);
            currentFragment = new WeakReference<>(fragment);
            selected = null;
            waiting = false;

            Context context = webView.getContext();
            TextView button = new TextView(context);
            button.setText("Save");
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
        } catch (Throwable t) {
            Log.e(TAG, "Could not add the Save button", t);
        }
    }

    /** Called by the patch with the request of the page to use or stop using items. */
    public static void onSelection(Object request) {
        try {
            if (request == null) return;
            List<?> actions = (List<?>) WazeTypes.call(request, "getActions");
            if (actions == null) return;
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
            if (!any) return;
            // A page can call Waze on another thread.
            ThemePacks.onMainThread(() -> {
                selected = keys;
                selectedPage = page();
                if (waiting) {
                    waiting = false;
                    ThemePacks.save(title(), keys, null);
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "Could not read the selected items", t);
        }
    }

    private static void onClick() {
        String page = page();
        if (selected != null && page != null && page.equals(selectedPage)) {
            ThemePacks.save(title(), selected, null);
        } else {
            waiting = true;
            ThemePacks.toast("Now tap the button of this page that applies the pack. "
                    + "It will be saved at the same time.");
        }
    }

    /** The address changes if the page goes from one pack to another. */
    private static String page() {
        WebView webView = findWebView(currentView.get());
        return webView == null ? null : webView.getUrl();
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
