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
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * The "Store pack" and "Save" buttons on Waze's theme pages, which are web pages.
 *
 * "Store pack" saves every item of the pack. The page gets the list of them from Waze's server when
 * it opens, and keeps it in the state of its React components, where it is read here. The page also
 * holds the user's login, which is not touched.
 *
 * "Save" saves only the selected items. The page only tells Waze which items are selected when its own button, which uses them, is tapped.
 * So after a tap on Save, the next tap on that button saves the items instead of using them. If
 * they are in use already, they are saved at once.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class ThemePackSaveButton {
    private static final String TAG = ThemePacks.TAG;
    private static final String STORE = "Store pack";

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

    /** Returns the name of the pack that the page shows, and its items. Null if there is none. */
    private static final String READ_PACK = "(function () {\n"
            + "var root = document.getElementById('copilot-root');\n"
            + "if (!root) return null;\n"
            + "var name = Object.keys(root).filter(function (key) {\n"
            + "return key.indexOf('__reactFiber$') === 0;\n"
            + "})[0];\n"
            + "var path = location.pathname.split('/');\n"
            + "function shown(campaign) {\n"
            + "return campaign && campaign.id && path.indexOf(String(campaign.id)) >= 0;\n"
            + "}\n"
            + "function find(fiber) {\n"
            + "var waiting = [fiber];\n"
            + "for (var steps = 0; waiting.length && steps < 20000; steps++) {\n"
            + "var current = waiting.pop();\n"
            + "var value = current.memoizedProps && current.memoizedProps.value;\n"
            + "if (value && typeof value === 'object') {\n"
            + "if (shown(value.themeCampaign)) return value.themeCampaign;\n"
            + "if (shown(value.carCampaign)) return value.carCampaign;\n"
            + "}\n"
            + "if (current.sibling) waiting.push(current.sibling);\n"
            + "if (current.child) waiting.push(current.child);\n"
            + "}\n"
            + "return null;\n"
            + "}\n"
            + "var campaign = name && find(root[name]);\n"
            + "if (!campaign) return null;\n"
            + "var items = [];\n"
            + "function add(type, key, item, character) {\n"
            + "if (key) items.push({ type: type, key: String(key), title: item.title || '', character: character });\n"
            + "}\n"
            + "(campaign.characters || [campaign]).forEach(function (character) {\n"
            + "var owner = character.characterName || '';\n"
            + "(character.cars || []).forEach(function (car) { add('car', car.carName, car, owner); });\n"
            + "(character.moods || []).forEach(function (mood) { add('mood', mood.moodName, mood, owner); });\n"
            + "(character.voices || []).forEach(function (voice) { add('voice', voice.voiceId, voice, owner); });\n"
            + "});\n"
            + "return { name: campaign.name || campaign.title || '', items: items, page: campaign };\n"
            + "})()";

    private static WeakReference<TextView> storeButton = new WeakReference<>(null);
    private static boolean storing;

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

            storing = false;

            Context context = webView.getContext();
            LinearLayout buttons = new LinearLayout(context);
            TextView store = button(context, buttons, view -> store());
            store.setText(STORE);
            storeButton = new WeakReference<>(store);
            currentButton = new WeakReference<>(button(context, buttons, view -> onClick()));
            setWaiting(false);
            // Keeps the buttons above the page, also if Waze adds the page later.
            buttons.setElevation(dp(context, 6));

            FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            int margin = dp(context, 8);
            layout.setMargins(margin, margin, margin, margin);
            webView.addView(buttons, layout);
        } catch (Throwable t) {
            Log.e(TAG, "Could not add the Save button", t);
        }
    }

    private static TextView button(Context context, LinearLayout parent, View.OnClickListener action) {
        TextView button = new TextView(context);
        button.setTextColor(Color.WHITE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(context, 48));
        button.setPadding(dp(context, 20), 0, dp(context, 20), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xFF0075E3);
        shape.setCornerRadius(dp(context, 24));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape, null));
        button.setOnClickListener(action);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        layout.setMargins(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4));
        parent.addView(button, layout);
        return button;
    }

    private static void store() {
        if (storing) return;
        WebView webView = findWebView(currentView.get());
        if (webView == null) {
            ThemePacks.toast("The page is not loaded yet");
            return;
        }
        storing = true;
        webView.evaluateJavascript(READ_PACK, answer -> {
            try {
                store(answer);
            } catch (Throwable t) {
                Log.e(TAG, "Could not read the items of the page", t);
                ThemePacks.toast("Could not read the items of this page");
                storing = false;
            }
        });
    }

    private static void store(String answer) throws JSONException {
        List<ThemePacks.Request> requests = new ArrayList<>();
        JSONObject pack = answer == null || answer.equals("null") ? null : new JSONObject(answer);
        JSONArray items = pack == null ? new JSONArray() : pack.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            requests.add(new ThemePacks.Request(item.getString("type"), item.getString("key"),
                    item.optString("title"), item.optString("character")));
        }
        if (requests.isEmpty()) {
            ThemePacks.toast("No pack found on this page. Open a pack and wait until it is shown.");
            storing = false;
            return;
        }
        String name = pack.optString("name").trim();
        // Another page can be open by the time it is done.
        TextView button = storeButton.get();
        ThemePacks.save(name.isEmpty() ? title() : name, requests, pack.optJSONObject("page"), (done, total) -> {
            if (button != null) button.setText(done + " of " + total);
        }, () -> {
            if (button != null) button.setText(STORE);
            if (button == storeButton.get()) storing = false;
        });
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
