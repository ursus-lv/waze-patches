package app.template.extension.waze;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * Adds a 2D/3D button to the row of map buttons that holds the music and sound buttons.
 *
 * Waze draws that row from a list of items. The item for the music button only needs an
 * AudioSdkButtonStateHolder, which supplies an icon and a click action, so a second item with
 * our own holder is drawn by Waze itself, in the same style.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class MapViewToggle {
    private static final String TAG = "MapViewToggle";

    private static final String HOLDER =
            "com.waze.main_screen.audio_sdk_button.presentation.AudioSdkButtonStateHolder";
    /** Button list item that wraps an AudioSdkButtonStateHolder. */
    private static final String AUDIO_ITEM = "com.waze.main_screen.b.l";
    /** StateFlowKt, where b(Object) is MutableStateFlow(value). */
    private static final String STATE_FLOW_KT = "kotlinx.coroutines.b.cg";
    /** MutableStateFlow, where e(Object) sets the value. */
    private static final String MUTABLE_STATE_FLOW = "kotlinx.coroutines.b.bk";
    /** ConfigManager, where c() returns the instance, e(key) reads a text and t(key, text) sets it. */
    private static final String CONFIG_MANAGER = "com.waze.ConfigManager";
    /** Kotlin's Function0. */
    private static final String FUNCTION = "g.h.a.a";

    // Values that Waze's own settings screen writes. The default is "AUTO".
    private static final String VIEW_2D = "2D";
    private static final String VIEW_3D = "3D manual";

    private static Object item;
    private static Object stateFlow;
    private static String shownLabel;
    private static Object noAction;

    private MapViewToggle() {
    }

    /** Called by the patch with the buttons Waze is about to show. */
    public static List<Object> addButton(List<Object> buttons) {
        try {
            synchronized (MapViewToggle.class) {
                if (item == null) {
                    item = createItem();
                } else {
                    showLabel(labelFor(readView()));
                }
            }
            // The original list is read only.
            List<Object> result = new ArrayList<>(buttons);
            result.add(item);
            return result;
        } catch (Throwable t) {
            Log.e(TAG, "Could not add the 2D/3D button", t);
            return buttons;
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

    private static Object createItem() throws Exception {
        String label = labelFor(readView());
        stateFlow = Class.forName(STATE_FLOW_KT).getMethod("b", Object.class)
                .invoke(null, createState(label));
        shownLabel = label;

        Class<?> holderType = Class.forName(HOLDER);
        Object holder = Proxy.newProxyInstance(
                holderType.getClassLoader(), new Class<?>[]{holderType}, new Holder());
        Constructor<?> constructor = Class.forName(AUDIO_ITEM).getConstructor(holderType);
        return constructor.newInstance(holder);
    }

    private static final class Holder implements InvocationHandler {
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
            // AUTO counts as 3D, so the first tap always gives a flat map.
            String next = VIEW_2D.equals(readView()) ? VIEW_3D : VIEW_2D;
            Object manager = configManager();
            Object key = perspectiveKey();
            manager.getClass().getMethod("t", key.getClass(), String.class)
                    .invoke(manager, key, next);
            synchronized (MapViewToggle.class) {
                showLabel(labelFor(next));
            }
        } catch (Throwable t) {
            Log.e(TAG, "Could not switch the map view", t);
        }
    }

    private static String readView() throws Exception {
        Object manager = configManager();
        Object key = perspectiveKey();
        return (String) manager.getClass().getMethod("e", key.getClass())
                .invoke(manager, key);
    }

    private static Object configManager() throws Exception {
        return Class.forName(CONFIG_MANAGER).getMethod("c").invoke(null);
    }

    private static Object perspectiveKey() throws Exception {
        return Class.forName("com.waze.config.ConfigValues")
                .getField("CONFIG_VALUE_MAP_PERSPECTIVE").get(null);
    }

    /** The button shows the view that a tap switches to. */
    private static String labelFor(String view) {
        return VIEW_2D.equals(view) ? "3D" : "2D";
    }

    private static void showLabel(String label) throws Exception {
        if (label.equals(shownLabel)) return;
        Class.forName(MUTABLE_STATE_FLOW).getMethod("e", Object.class)
                .invoke(stateFlow, createState(label));
        shownLabel = label;
    }

    private static Object createState(String label) throws Exception {
        return Class.forName(HOLDER + "$State")
                .getConstructor(Drawable.class, Bitmap.class)
                .newInstance(null, drawLabel(label));
    }

    private static Bitmap drawLabel(String label) {
        int size = 192;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Readable on both the light and the dark button background.
        paint.setColor(0xFF0A84FF);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size * 0.6f);
        float baseline = size / 2f - (paint.ascent() + paint.descent()) / 2f;
        new Canvas(bitmap).drawText(label, size / 2f, baseline, paint);
        return bitmap;
    }
}
