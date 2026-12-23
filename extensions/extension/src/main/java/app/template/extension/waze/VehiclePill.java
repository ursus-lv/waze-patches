package app.template.extension.waze;

import android.annotation.SuppressLint;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Turns Waze's vehicle dropdown ("Car info") into an icon of the selected vehicle.
 *
 * Waze's own view is kept, so the arrow and the tap action stay the same. The icons are the ones Waze
 * shows on the route overview screen. The background is that of the compass and the other buttons.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class VehiclePill {
    private static final String TAG = "VehiclePill";

    /** Name of the resource package, which stays the same if the app's package name is changed. */
    private static final String RESOURCE_PACKAGE = "com.waze";

    /** Function0, the type of a Kotlin lambda without parameters. */
    private static final String FUNCTION0 = "g.h.a.a";
    /** StateFlow, where d() returns the current value. */
    private static final String STATE_FLOW = "kotlinx.coroutines.b.cd";
    private static final String ALIGNMENT = "androidx.compose.ui.Alignment";
    /** Holds which quick settings page is open. c(page, origin) opens one. */
    private static final String QUICK_SETTINGS = "com.waze.settings.gr";

    private static final int TOP_MARGIN_DP = 8;
    private static final int ICON_ARROW_GAP_DP = 4;

    private static final int SHADOW_DP = 3;
    /** Space for the shadow, which is not drawn outside the view. */
    private static final int SHADOW_SPACE_DP = 6;

    /** ARGB, or 0 if not known. Then the dropdown keeps Waze's blue and white. */
    private static int backgroundColor;
    private static int arrowColor;

    private static Object pickerAction;
    private static Object vehicleFlow;
    private static Method vehicleFlowValue;

    private VehiclePill() {
    }

    /** Called by the patch when Waze creates the dropdown. Returns false if Waze should go on as usual. */
    public static boolean setUp(FrameLayout pill) {
        if (!PatchSettings.isVehicleDropdownEnabled()) return false;
        try {
            TextView label = findLabel(pill);
            if (label == null) throw new IllegalStateException("No label");

            IconUpdater updater = new IconUpdater(pill, label);
            // Fails here, before anything is changed, if the icon can't be shown.
            updater.update();

            label.setText("");
            label.setCompoundDrawablePadding(dp(pill, ICON_ARROW_GAP_DP));
            int space = dp(pill, SHADOW_SPACE_DP);
            pill.setPadding(space, dp(pill, TOP_MARGIN_DP), space, space);
            pill.setClipToPadding(false);
            // The view with the background.
            ((View) label.getParent()).setElevation(dp(pill, SHADOW_DP));
            pill.addOnAttachStateChangeListener(updater);
            if (pill.isAttachedToWindow()) updater.onViewAttachedToWindow(pill);
            pill.setTag(updater);
            // Waze hides the view until it has a name to show.
            pill.setVisibility(View.VISIBLE);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Could not show the vehicle icon", t);
            return false;
        }
    }

    /**
     * Called by the patch with the colors of Waze's theme each time Waze draws the dropdown, which
     * it also does when it switches between light and dark.
     */
    public static void setColors(Object colors) {
        try {
            // The background of the compass and the other buttons, and the text color.
            int background = color(colors, "j");
            int arrow = color(colors, "o");
            backgroundColor = background;
            arrowColor = arrow;
        } catch (Throwable t) {
            Log.e(TAG, "Could not read the colors", t);
        }
    }

    /** Compose keeps the ARGB value of a color in the upper half of a long. */
    private static int color(Object colors, String name) throws Exception {
        return (int) ((long) colors.getClass().getMethod(name).invoke(colors) >>> 32);
    }

    /** Called by the patch when Waze sets a text. Returns true if the view shows an icon instead. */
    public static boolean isSetUp(FrameLayout pill) {
        return pill.getTag() instanceof IconUpdater;
    }

    /** Called by the patch for where Waze places the dropdown on the map without a route. */
    public static Object alignment(Object original) {
        if (!PatchSettings.isVehicleDropdownEnabled()) return original;
        try {
            Object companion = Class.forName(ALIGNMENT).getField("Companion").get(null);
            return companion.getClass().getMethod("getTopCenter").invoke(companion);
        } catch (Throwable t) {
            Log.e(TAG, "Could not move the dropdown", t);
            return original;
        }
    }

    /** Called by the patch for the tap action of the dropdown that it adds to the drive screen. */
    public static synchronized Object pickerAction() throws ClassNotFoundException {
        // The same object is returned each time, so that Compose does not see a change.
        if (pickerAction == null) {
            Class<?> function = Class.forName(FUNCTION0);
            pickerAction = Proxy.newProxyInstance(
                    function.getClassLoader(), new Class<?>[]{function}, new PickerAction());
        }
        return pickerAction;
    }

    private static final class PickerAction implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            switch (method.getName()) {
                case "invoke":
                    openPicker();
                    return null;
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return "VehiclePill";
                default:
                    return null;
            }
        }
    }

    private static void openPicker() {
        try {
            Class.forName(QUICK_SETTINGS).getMethod("c", String.class, String.class)
                    .invoke(null, "quick_navigation", "MAP");
        } catch (Throwable t) {
            Log.e(TAG, "Could not open the vehicle choice", t);
        }
    }

    /**
     * Keeps the icon the same as the selected vehicle, and the colors the same as Waze's theme.
     *
     * The vehicle can also be changed on other screens. Waze keeps the current value in memory, so
     * comparing it before each frame costs almost nothing.
     */
    private static final class IconUpdater
            implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private final FrameLayout pill;
        private final TextView label;
        private String shownVehicle;
        private int shownBackground;
        private int shownArrow;
        private boolean failed;
        private ViewTreeObserver observer;

        IconUpdater(FrameLayout pill, TextView label) {
            this.pill = pill;
            this.label = label;
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            onViewDetachedFromWindow(view);
            observer = view.getViewTreeObserver();
            observer.addOnPreDrawListener(this);
        }

        @Override
        public void onViewDetachedFromWindow(View view) {
            if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
            // An observer that is no longer alive was merged into the current one.
            view.getViewTreeObserver().removeOnPreDrawListener(this);
            observer = null;
        }

        @Override
        public boolean onPreDraw() {
            if (failed) return true;
            try {
                update();
            } catch (Throwable t) {
                // Not tried again, because this runs before every frame.
                failed = true;
                Log.e(TAG, "Could not update the vehicle icon", t);
            }
            return true;
        }

        void update() throws Exception {
            String vehicle = selectedVehicle();
            if (!vehicle.equals(shownVehicle)) {
                showIcon(label, vehicle);
                shownVehicle = vehicle;
            }
            if (backgroundColor != shownBackground || arrowColor != shownArrow) {
                showColors(pill, label);
                shownBackground = backgroundColor;
                shownArrow = arrowColor;
            }
        }
    }

    /** Returns PRIVATE, TAXI or MOTORCYCLE. */
    private static String selectedVehicle() throws Exception {
        if (vehicleFlowValue == null) {
            Object config = Class.forName("com.waze.config.ConfigValues")
                    .getField("CONFIG_VALUE_ROUTING_VEHICLE_TYPE_CHOICE").get(null);
            vehicleFlow = config.getClass().getMethod("l").invoke(config);
            vehicleFlowValue = Class.forName(STATE_FLOW).getMethod("d");
        }
        return String.valueOf(vehicleFlowValue.invoke(vehicleFlow));
    }

    private static void showIcon(TextView label, String vehicle) {
        Drawable icon = drawable(label, iconName(vehicle));
        // The arrow that Waze put on the right.
        Drawable arrow = label.getCompoundDrawables()[2];
        label.setCompoundDrawablesWithIntrinsicBounds(icon, null, arrow, null);
        label.setContentDescription(string(label, "VEHICLE_TYPE"));
    }

    private static void showColors(FrameLayout pill, TextView label) {
        // Waze's other views with the same background must keep their color.
        ((View) label.getParent()).getBackground().mutate();
        pill.setBackgroundColor(backgroundColor);
        // The arrow is white, which can't be seen on the light background.
        Drawable arrow = label.getCompoundDrawables()[2];
        if (arrow != null) arrow.mutate().setTintList(ColorStateList.valueOf(arrowColor));
    }

    private static String iconName(String vehicle) {
        switch (vehicle) {
            case "TAXI":
                return "t2_type_taxi_active";
            case "MOTORCYCLE":
                return "t2_type_motorbike_active";
            default:
                // Waze also shows a car when the type is not known.
                return "t2_type_car_active";
        }
    }

    @SuppressLint("DiscouragedApi")
    private static Drawable drawable(View view, String name) {
        Resources resources = view.getResources();
        int id = resources.getIdentifier(name, "drawable", RESOURCE_PACKAGE);
        if (id == 0) throw new Resources.NotFoundException(name);
        return view.getContext().getDrawable(id);
    }

    @SuppressLint("DiscouragedApi")
    private static String string(View view, String name) {
        int id = view.getResources().getIdentifier(name, "string", RESOURCE_PACKAGE);
        return id == 0 ? null : view.getResources().getString(id);
    }

    private static TextView findLabel(View view) {
        if (view instanceof TextView) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView label = findLabel(group.getChildAt(i));
                if (label != null) return label;
            }
        }
        return null;
    }

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }
}
