package app.template.extension.waze;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the "Map view" switch of Waze's map display settings under the compass.
 *
 * Waze's own view is used, but it only gets the option that is in use, which makes it one option
 * wide. A tap goes on to the next option.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class MapViewToggle {
    private static final String TAG = "MapViewToggle";

    /** Name of the resource package, which stays the same if the app's package name is changed. */
    private static final String RESOURCE_PACKAGE = "com.waze";

    /** ConfigManager, where c() returns the instance, e(key) reads a text and t(key, text) sets it. */
    private static final String CONFIG_MANAGER = "com.waze.ConfigManager";
    /** Kotlin's Function1. */
    private static final String FUNCTION1 = "g.h.a.l";
    /** The switch in the settings. c(List) sets the texts and b(index, animate) selects one. */
    private static final String SELECTOR = "com.waze.view.c.a";
    /** b.a() returns an object of type a, where c(id, arguments) returns a text in Waze's language. */
    private static final String STRINGS = "com.waze.shared_infra.o.";

    /** The values that Waze's settings write, in the order of the options there. */
    private static final String[] VIEWS = {"3D manual", "AUTO", "2D"};
    private static final String[] NAMES = {"THREE_D", "AUTO", "TWO_D"};
    /** The default, which Waze's settings also call "Auto". */
    private static final int AUTO = 1;

    /** The size of the compass and the space that Waze leaves between buttons. */
    private static final float BELOW_COMPASS_DP = 56 + 8;
    /** The switch is only 30 dp high. This makes the area to tap 48 dp high. */
    private static final int EXTRA_TAP_HEIGHT_DP = 18;
    /** Same as the other map buttons. In the settings there is no shadow. */
    private static final int SHADOW_DP = 3;

    // Any numbers that differ from each other. Compose uses them to tell the two cases apart.
    private static final int GROUP_SHOWN = 0x2D3D0001;
    private static final int GROUP_HIDDEN = 0x2D3D0002;

    private static Composables composables;
    private static boolean failed;

    private MapViewToggle() {
    }

    /**
     * Called by the patch after Waze draws the compass, with the same values. The compass is null
     * if it is turned off in Waze's settings. This is for where Waze stacks its buttons in a column.
     */
    public static void drawInColumn(
            Object compass, Object modifier, boolean visible, int unused, Object composer, int flags) {
        draw(modifier, visible, false, 0, composer);
    }

    /** As above, for where Waze places the compass at a fixed position. */
    public static void drawBelow(
            Object compass, Object modifier, boolean visible, int unused, Object composer, int flags) {
        draw(modifier, visible, false, compass == null ? 0 : BELOW_COMPASS_DP, composer);
    }

    /** As above, for code that also runs in portrait, where Waze draws the compass elsewhere. */
    public static void drawBelowInLandscape(
            Object compass, Object modifier, boolean visible, int unused, Object composer, int flags) {
        draw(modifier, visible, true, compass == null ? 0 : BELOW_COMPASS_DP, composer);
    }

    private static void draw(
            Object modifier, boolean visible, boolean onlyLandscape, float top, Object composer) {
        if (failed) return;
        try {
            // Everything that can go wrong is done here, before anything is drawn.
            if (composables == null) composables = new Composables();
        } catch (Throwable t) {
            failed = true;
            Log.e(TAG, "Could not add the map view switch", t);
            return;
        }
        try {
            composables.draw(modifier, visible, onlyLandscape, top, composer);
        } catch (InvocationTargetException e) {
            // Compose can't continue after a failure halfway, and uses some exceptions itself.
            if (e.getCause() instanceof RuntimeException) throw (RuntimeException) e.getCause();
            if (e.getCause() instanceof Error) throw (Error) e.getCause();
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The parts of Compose and Waze that draw the switch. */
    private static final class Composables {
        private final Method startGroup;
        private final Method endGroup;
        private final Method consume;
        private final Object localConfiguration;
        private final Method collectAsState;
        private final Method stateValue;
        private final Method padding;
        private final Method androidView;
        private final Method colors;
        private final Method isDark;

        private final Object viewFlow;
        private final Object factory;
        /** Always the same object for the same content, so Compose only updates after a change. */
        private final Map<String, Object> updates = new HashMap<>();

        Composables() throws Exception {
            Class<?> composer = Class.forName("androidx.compose.runtime.Composer");
            startGroup = composer.getMethod("startReplaceGroup", int.class);
            endGroup = composer.getMethod("endReplaceGroup");
            consume = composer.getMethod(
                    "consume", Class.forName("androidx.compose.runtime.CompositionLocal"));
            localConfiguration = Class
                    .forName("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt")
                    .getMethod("getLocalConfiguration").invoke(null);

            // StateFlow, CoroutineContext.
            collectAsState = Class.forName("androidx.compose.runtime.SnapshotStateKt").getMethod(
                    "collectAsState",
                    Class.forName("kotlinx.coroutines.b.cd"),
                    Class.forName("g.d.k"),
                    Class.forName("androidx.compose.runtime.SnapshotMutationPolicy"),
                    composer, int.class, int.class);
            stateValue = Class.forName("androidx.compose.runtime.State").getMethod("getValue");

            Class<?> modifier = Class.forName("androidx.compose.ui.Modifier");
            padding = Class.forName("androidx.compose.foundation.layout.PaddingKt").getMethod(
                    "padding-qDBjuR0$default", modifier, float.class, float.class, float.class,
                    float.class, int.class, Object.class);

            Class<?> function = Class.forName(FUNCTION1);
            androidView = Class.forName("androidx.compose.ui.viewinterop.AndroidView_androidKt")
                    .getMethod("AndroidView", function, modifier, function, composer,
                            int.class, int.class);

            // The colors of Waze's current theme.
            colors = Class.forName("com.waze.uid.r").getMethod("d", composer);
            isDark = colors.getReturnType().getMethod("V");

            Object key = perspectiveKey();
            viewFlow = key.getClass().getMethod("l").invoke(key);

            // Fails here if Waze's view can't be used.
            Selector.check();
            factory = function(context -> new Selector((Context) context));
            for (int option = 0; option < VIEWS.length; option++) {
                int shown = option;
                updates.put(option + "false", function(view -> ((Selector) view).show(shown, false)));
                updates.put(option + "true", function(view -> ((Selector) view).show(shown, true)));
            }
        }

        void draw(Object modifier, boolean visible, boolean onlyLandscape, float top, Object composer)
                throws ReflectiveOperationException {
            boolean shown = visible;
            if (onlyLandscape) {
                Configuration configuration =
                        (Configuration) consume.invoke(composer, localConfiguration);
                shown &= configuration.orientation == Configuration.ORIENTATION_LANDSCAPE;
            }
            startGroup.invoke(composer, shown ? GROUP_SHOWN : GROUP_HIDDEN);
            if (shown) {
                // Also changes when the view is changed in Waze's settings.
                // 3: use the default values for the second and third parameter.
                Object state = collectAsState.invoke(null, viewFlow, null, null, composer, 0, 3);
                int option = optionOf(stateValue.invoke(state));
                boolean dark = (boolean) isDark.invoke(colors.invoke(null, composer));
                // 13: use the default values for all sides except the top.
                Object placed = top == 0 ? modifier
                        : padding.invoke(null, modifier, 0f, top, 0f, 0f, 13, null);
                androidView.invoke(
                        null, factory, placed, updates.get(option + "" + dark), composer, 0, 0);
            }
            endGroup.invoke(composer);
        }
    }

    private interface Function1 {
        Object call(Object argument) throws Exception;
    }

    private static Object function(Function1 action) throws Exception {
        Class<?> type = Class.forName(FUNCTION1);
        InvocationHandler handler = (proxy, method, args) -> {
            switch (method.getName()) {
                case "invoke":
                    return action.call(args[0]);
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return "MapViewToggle.Function1";
                default:
                    return null;
            }
        };
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    /** Holds Waze's view and handles the taps, because that view only knows how to slide. */
    @SuppressLint("ViewConstructor")
    private static final class Selector extends FrameLayout {
        private View selector;
        private boolean shownDark;

        Selector(Context context) {
            super(context);
            setPadding(0, 0, 0, dp(EXTRA_TAP_HEIGHT_DP));
            // Do not cut off the shadow.
            setClipToPadding(false);
            setClipChildren(false);
            setOnClickListener(view -> selectNext());
        }

        static void check() throws Exception {
            Class<?> type = Class.forName(SELECTOR);
            type.getConstructor(Context.class);
            type.getMethod("c", List.class);
            type.getMethod("b", int.class, boolean.class);
            for (String name : NAMES) text(name);
            text("MAP_CAMERA_TYPE");
        }

        Object show(int option, boolean dark) throws Exception {
            try {
                if (selector == null || dark != shownDark) {
                    View created = create(dark);
                    removeAllViews();
                    addView(created, new LayoutParams(
                            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
                    selector = created;
                    shownDark = dark;
                }
                String name = text(NAMES[option]);
                Class<?> type = selector.getClass();
                type.getMethod("c", List.class).invoke(selector, Collections.singletonList(name));
                // Gives the text the color of the selected option.
                type.getMethod("b", int.class, boolean.class).invoke(selector, 0, false);
                setContentDescription(text("MAP_CAMERA_TYPE") + ": " + name);
            } catch (Exception e) {
                Log.e(TAG, "Could not show the map view", e);
            }
            return WazeTypes.unit();
        }

        private View create(boolean dark) throws Exception {
            // The view takes its colors from resources, which follow the phone's dark mode. The
            // colors of the map screen can differ from that.
            ContextThemeWrapper context = new ContextThemeWrapper(getContext(), 0) {
                @Override
                protected void onApplyThemeResource(
                        Resources.Theme theme, int resource, boolean first) {
                    // Android has already copied the theme of the screen. Without a theme of our
                    // own, it would now put its default theme over that.
                }
            };
            Configuration configuration = new Configuration();
            configuration.uiMode =
                    dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
            context.applyOverrideConfiguration(configuration);

            ViewGroup view = (ViewGroup) Class.forName(SELECTOR)
                    .getConstructor(Context.class).newInstance(context);
            view.setClipChildren(false);
            ViewGroup content = (ViewGroup) view.getChildAt(0);
            content.setClipChildren(false);
            // Waze's margin is for the row in the settings.
            ((MarginLayoutParams) content.getLayoutParams()).setMargins(0, 0, 0, 0);
            // The card that holds the options.
            content.getChildAt(0).setElevation(dp(SHADOW_DP));
            return view;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            return true;
        }

        private int dp(int value) {
            return Math.round(value * getResources().getDisplayMetrics().density);
        }
    }

    private static void selectNext() {
        try {
            Object manager = Class.forName(CONFIG_MANAGER).getMethod("c").invoke(null);
            Object key = perspectiveKey();
            Object view = manager.getClass().getMethod("e", key.getClass()).invoke(manager, key);
            manager.getClass().getMethod("t", key.getClass(), String.class)
                    .invoke(manager, key, VIEWS[(optionOf(view) + 1) % VIEWS.length]);
        } catch (Throwable t) {
            Log.e(TAG, "Could not switch the map view", t);
        }
    }

    private static int optionOf(Object view) {
        for (int i = 0; i < VIEWS.length; i++) {
            if (VIEWS[i].equals(view)) return i;
        }
        return AUTO;
    }

    private static Object perspectiveKey() throws Exception {
        return Class.forName("com.waze.config.ConfigValues")
                .getField("CONFIG_VALUE_MAP_PERSPECTIVE").get(null);
    }

    /** Waze's texts do not follow the phone's language, but the one chosen in Waze. */
    @SuppressLint("DiscouragedApi")
    private static String text(String name) throws Exception {
        int id = ThemePacks.application().getResources()
                .getIdentifier(name, "string", RESOURCE_PACKAGE);
        if (id == 0) throw new Resources.NotFoundException(name);
        Object strings = Class.forName(STRINGS + "b").getMethod("a").invoke(null);
        return (String) Class.forName(STRINGS + "a").getMethod("c", int.class, Object[].class)
                .invoke(strings, id, new Object[0]);
    }
}
