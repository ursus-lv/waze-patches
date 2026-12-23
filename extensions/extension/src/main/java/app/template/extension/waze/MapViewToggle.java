package app.template.extension.waze;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.Log;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Draws a 2D/3D button under the compass.
 *
 * Waze's own music button only needs an AudioSdkButtonStateHolder, which supplies an icon and a
 * click action. Drawing that button with our own holder gives a button in the same style.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class MapViewToggle {
    private static final String TAG = "MapViewToggle";

    /** Name of the resource package, which stays the same if the app's package name is changed. */
    private static final String RESOURCE_PACKAGE = "com.waze";

    private static final String HOLDER =
            "com.waze.main_screen.audio_sdk_button.presentation.AudioSdkButtonStateHolder";
    /** StateFlowKt, where b(Object) is MutableStateFlow(value). */
    private static final String STATE_FLOW_KT = "kotlinx.coroutines.b.cg";
    /** ConfigManager, where c() returns the instance, e(key) reads a text and t(key, text) sets it. */
    private static final String CONFIG_MANAGER = "com.waze.ConfigManager";
    /** Kotlin's Function0. */
    private static final String FUNCTION = "g.h.a.a";

    // Values that Waze's own settings screen writes. The default is "AUTO".
    private static final String VIEW_2D = "2D";
    private static final String VIEW_3D = "3D manual";

    /** The size of the compass and the space that Waze leaves between buttons. */
    private static final float BELOW_COMPASS_DP = 56 + 8;
    /** Room around the icon, so that the round button does not cut off its corners. */
    private static final float ICON_MARGIN = 1.1f;

    // Any numbers that differ from each other. Compose uses them to tell the two cases apart.
    private static final int GROUP_SHOWN = 0x2D3D0001;
    private static final int GROUP_HIDDEN = 0x2D3D0002;

    private static Composables composables;
    private static boolean failed;
    private static Object noAction;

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
            Log.e(TAG, "Could not add the 2D/3D button", t);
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

    /**
     * Called by the patch with the long press action of each button that has an
     * AudioSdkButtonStateHolder. Waze's action asks to hide the audio player, which would hide the
     * music button, so a long press on the 2D/3D button does nothing.
     */
    public static Object longPressAction(Object holder, Object action) {
        try {
            if (!Proxy.isProxyClass(holder.getClass())
                    || !(Proxy.getInvocationHandler(holder) instanceof Holder)) {
                return action;
            }
            synchronized (MapViewToggle.class) {
                // Always the same object, so Compose does not see a change each time it draws.
                if (noAction == null) {
                    Class<?> function = Class.forName(FUNCTION);
                    noAction = Proxy.newProxyInstance(
                            function.getClassLoader(), new Class<?>[]{function}, new NoAction());
                }
                return noAction;
            }
        } catch (Throwable t) {
            Log.e(TAG, "Could not replace the long press action", t);
            return action;
        }
    }

    /** The parts of Compose and Waze that draw the button. */
    private static final class Composables {
        private final Method startGroup;
        private final Method endGroup;
        private final Method consume;
        private final Object localConfiguration;
        private final Method collectAsState;
        private final Method stateValue;
        private final Method padding;
        private final Method button;

        private final Object viewFlow;
        private final Object holder2d;
        private final Object holder3d;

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

            Class<?> holder = Class.forName(HOLDER);
            // AudioSdkButtonV1.
            button = Class.forName("com.waze.main_screen.b.b.f").getMethod(
                    "f", holder, modifier, Class.forName(FUNCTION), composer, int.class);

            Object key = perspectiveKey();
            viewFlow = key.getClass().getMethod("l").invoke(key);
            holder2d = createHolder(holder, "camera_2d_selected");
            holder3d = createHolder(holder, "camera_3d_selected");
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
                // Also changes the icon when the view is changed in Waze's settings.
                // 3: use the default values for the second and third parameter.
                Object state = collectAsState.invoke(null, viewFlow, null, null, composer, 0, 3);
                Object holder = VIEW_2D.equals(stateValue.invoke(state)) ? holder2d : holder3d;
                // 13: use the default values for all sides except the top.
                Object placed = top == 0 ? modifier
                        : padding.invoke(null, modifier, 0f, top, 0f, 0f, 13, null);
                button.invoke(null, holder, placed, null, composer, 0);
            }
            endGroup.invoke(composer);
        }
    }

    private static final class NoAction implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return "MapViewToggle.NoAction";
                default:
                    return null;
            }
        }
    }

    private static Object createHolder(Class<?> type, String icon) throws Exception {
        Object state = Class.forName(HOLDER + "$State")
                .getConstructor(Drawable.class, Bitmap.class)
                .newInstance(null, drawIcon(icon));
        Object flow = Class.forName(STATE_FLOW_KT).getMethod("b", Object.class).invoke(null, state);
        return Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[]{type}, new Holder(flow));
    }

    private static final class Holder implements InvocationHandler {
        private final Object stateFlow;

        Holder(Object stateFlow) {
            this.stateFlow = stateFlow;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "getState":
                    return stateFlow;
                case "onClicked":
                    toggle();
                    return null;
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return "MapViewToggle";
                default:
                    // reportClick, setAudioAppButtonIcon and close have nothing to do here.
                    return null;
            }
        }
    }

    private static void toggle() {
        try {
            Object manager = Class.forName(CONFIG_MANAGER).getMethod("c").invoke(null);
            Object key = perspectiveKey();
            Object view = manager.getClass().getMethod("e", key.getClass()).invoke(manager, key);
            // AUTO counts as 3D, so the first tap always gives a flat map.
            manager.getClass().getMethod("t", key.getClass(), String.class)
                    .invoke(manager, key, VIEW_2D.equals(view) ? VIEW_3D : VIEW_2D);
        } catch (Throwable t) {
            Log.e(TAG, "Could not switch the map view", t);
        }
    }

    private static Object perspectiveKey() throws Exception {
        return Class.forName("com.waze.config.ConfigValues")
                .getField("CONFIG_VALUE_MAP_PERSPECTIVE").get(null);
    }

    /** Waze stretches the image over the whole button, so this puts the icon inside a square. */
    @SuppressLint("DiscouragedApi")
    private static Bitmap drawIcon(String name) throws Exception {
        Context context = ThemePacks.application();
        int id = context.getResources().getIdentifier(name, "drawable", RESOURCE_PACKAGE);
        if (id == 0) throw new Resources.NotFoundException(name);
        Drawable icon = context.getDrawable(id);
        int width = icon.getIntrinsicWidth();
        int height = icon.getIntrinsicHeight();
        int size = (int) Math.ceil(Math.hypot(width, height) * ICON_MARGIN);
        int left = (size - width) / 2;
        int top = (size - height) / 2;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        icon.setBounds(left, top, left + width, top + height);
        icon.draw(new Canvas(bitmap));
        return bitmap;
    }
}
