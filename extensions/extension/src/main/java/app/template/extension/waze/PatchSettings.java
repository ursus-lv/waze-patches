package app.template.extension.waze;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.Log;
import android.view.View;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Settings of the patches, and the "Patch settings" page for them in Waze's own settings.
 *
 * The page is made of the same parts as Waze's other settings pages, so Waze shows and opens it.
 *
 * Reflection is used because most of these names are minified and differ between Waze versions.
 * The names below are for Waze 5.29.5.0.
 */
@SuppressWarnings("unused")
public final class PatchSettings {
    private static final String TAG = "PatchSettings";

    private static final String PREFERENCES = "morphe_patch_settings";
    private static final String VEHICLE_DROPDOWN = "vehicle_icon_dropdown";
    private static final String RAW_GPS = "raw_gps";
    private static final String DEBUG_TOOLS = "debug_tools";
    private static final String DEVELOPER_SETTINGS = "morphe_developer_settings";
    private static final String THEME_PACKS = "morphe_theme_packs";
    private static final String MAP_STYLES = "morphe_map_styles";

    /** Name of the resource package, which stays the same if the app's package name is changed. */
    private static final String RESOURCE_PACKAGE = "com.waze";

    private static final String PAGE_ID = "morphe_patches";
    /** The "About" row of Waze's settings. The page is added above it. */
    private static final String ABOUT_ID = "about";

    /** Any setting. s() returns its id. */
    private static final String SETTING = "com.waze.settings.tree.f";
    /** A setting with children. i() returns them and B(List) sets them. */
    private static final String SETTING_GROUP = "com.waze.settings.tree.g";
    private static final String PAGE = "com.waze.settings.tree.d.o";
    private static final String SWITCH = "com.waze.settings.tree.d.t";
    private static final String DESCRIPTION = "com.waze.settings.tree.d.m";
    /** A row that opens an activity. */
    private static final String ACTIVITY_ROW = "com.waze.settings.tree.d.j";
    /** Q() returns the value of a switch, S(View, boolean) allows a change and R(View, boolean) makes it. */
    private static final String SWITCH_HANDLER = "com.waze.settings.tree.c.b";
    private static final String SETTING_TYPE = "com.waze.settings.bi";
    private static final String ICON = "com.waze.settings.tree.d";
    /** i(Integer) makes an icon from a resource. */
    private static final String ICONS = "com.waze.settings.tree.a.d";
    private static final String TEXT = "com.waze.ui.aa.n";
    /** d(String) makes a text. */
    private static final String TEXTS = "com.waze.ui.ab.b";

    private static final String CONFIG_VALUES = "com.waze.config.ConfigValues";
    /** A value of Waze's configuration. b() returns it and d(Object) changes it. */
    private static final String CONFIG_VALUE = "com.waze.config.f";
    private static final String RAW_GPS_CONFIG = "CONFIG_VALUE_GPS_SHOW_RAW_GPS";
    /** Also changed by the search command ##@debugtools. */
    private static final String DEBUG_TOOLS_CONFIG = "CONFIG_VALUE_REALTIME_DEBUG_TOOLS_ENABLED";
    /**
     * Waze's list of internal settings. The search command ##@config only opens it if the debug
     * tools are on, but the activity itself does not check that. Its name is not minified.
     */
    private static final String DEVELOPER_SETTINGS_ACTIVITY = "com.waze.config.DebugConfigListActivity";
    /** b(String, callback) runs a hidden search command. */
    private static final String SEARCH = "com.waze.search.SearchNativeManager";
    private static final String CALLBACK = "g.h.a.l";
    /** Turns the raw GPS location on or off, and saves the choice in Waze's configuration. */
    private static final String RAW_GPS_COMMAND = "##@rawgps";

    /** The value that Waze was started with. */
    private static Boolean vehicleDropdownActive;

    private PatchSettings() {
    }

    /**
     * Whether the vehicle dropdown is changed by the patch.
     *
     * Stays the same until Waze is restarted, because Compose does not allow the patched code to
     * take another path on a screen that is already shown.
     */
    public static synchronized boolean isVehicleDropdownEnabled() {
        if (vehicleDropdownActive == null) {
            boolean enabled = true;
            try {
                enabled = isVehicleDropdownSelected(application());
            } catch (Throwable t) {
                Log.e(TAG, "Could not read the settings", t);
            }
            vehicleDropdownActive = enabled;
        }
        return vehicleDropdownActive;
    }

    /** Called by the patch with the main page of Waze's settings, each time Waze creates it. */
    public static void addPage(Object mainPage) {
        ThemePacksActivity.wazeIsRunning = true;
        try {
            Class<?> group = Class.forName(SETTING_GROUP);
            Method id = Class.forName(SETTING).getMethod("s");
            List<Object> settings = new ArrayList<>((List<?>) group.getMethod("i").invoke(mainPage));

            int position = settings.size();
            for (int i = 0; i < settings.size(); i++) {
                Object settingId = id.invoke(settings.get(i));
                if (PAGE_ID.equals(settingId)) return;
                if (ABOUT_ID.equals(settingId)) position = i;
            }
            settings.add(position, createPage());
            group.getMethod("B", List.class).invoke(mainPage, settings);
        } catch (Throwable t) {
            Log.e(TAG, "Could not add the settings page", t);
        }
    }

    private static Object createPage() throws Exception {
        Class<?> text = Class.forName(TEXT);
        Class<?> handler = Class.forName(SWITCH_HANDLER);

        Object vehicleDropdown = Class.forName(SWITCH)
                .getConstructor(String.class, String.class, String.class, handler)
                .newInstance(VEHICLE_DROPDOWN, "Vehicle icon dropdown", null,
                        Proxy.newProxyInstance(handler.getClassLoader(), new Class<?>[]{handler},
                                new VehicleDropdownHandler()));
        Object description = Class.forName(DESCRIPTION)
                .getConstructor(String.class, text, boolean.class)
                .newInstance(VEHICLE_DROPDOWN + "_description", text(
                        "Shows the vehicle dropdown under the compass, also during a drive, with an "
                                + "icon. When off, Waze shows its own dropdown. A change needs a "
                                + "restart of Waze."), false);

        Object rawGps = Class.forName(SWITCH)
                .getConstructor(String.class, String.class, String.class, handler)
                .newInstance(RAW_GPS, "Raw GPS location", null,
                        Proxy.newProxyInstance(handler.getClassLoader(), new Class<?>[]{handler},
                                new RawGpsHandler()));
        Object rawGpsDescription = Class.forName(DESCRIPTION)
                .getConstructor(String.class, text, boolean.class)
                .newInstance(RAW_GPS + "_description", text(
                        "Also shows on the map where the GPS places you, before Waze moves you onto "
                                + "the road. Same as typing " + RAW_GPS_COMMAND + " in the search."),
                        false);

        List<Object> settings = new ArrayList<>(Arrays.asList(
                vehicleDropdown, description, rawGps, rawGpsDescription));
        if (hasActivity(MapStylesActivity.class)) {
            settings.add(activityRow(MAP_STYLES, "Map styles", MapStylesActivity.class));
        }
        if (hasActivity(ThemePacksActivity.class)) {
            settings.add(activityRow(THEME_PACKS, "Saved packs", ThemePacksActivity.class));
        }

        settings.add(Class.forName(SWITCH)
                .getConstructor(String.class, String.class, String.class, handler)
                .newInstance(DEBUG_TOOLS, "Debug tools", null,
                        Proxy.newProxyInstance(handler.getClassLoader(), new Class<?>[]{handler},
                                new DebugToolsHandler())));
        settings.add(activityRow(DEVELOPER_SETTINGS, "Developer settings",
                Class.forName(DEVELOPER_SETTINGS_ACTIVITY)));
        settings.add(Class.forName(DESCRIPTION)
                .getConstructor(String.class, text, boolean.class)
                .newInstance(DEVELOPER_SETTINGS + "_description", text(
                        "Debug tools adds Waze's own debug items. Developer settings opens Waze's "
                                + "list of internal settings, also when debug tools are off. A wrong "
                                + "value there can break Waze."), false));

        // The type of a page is the first constant. Waze passes no name for its statistics on its
        // own test page either, and then does not report that the page is used.
        Class<?> type = Class.forName(SETTING_TYPE);
        Object pageType = ((Object[]) type.getMethod("values").invoke(null))[0];
        return Class.forName(PAGE)
                .getConstructor(String.class, String.class, text, Class.forName(ICON), type, List.class)
                .newInstance(PAGE_ID, null, text("Patch settings"), icon("setting_icon_general"),
                        pageType, settings);
    }

    private static Object activityRow(String id, String title, Class<?> activity) throws Exception {
        return Class.forName(ACTIVITY_ROW)
                .getConstructor(String.class, String.class, Class.forName(TEXT), Class.forName(ICON),
                        Class.class)
                .newInstance(id, id.toUpperCase(Locale.ROOT), text(title),
                        icon("setting_icon_general"), activity);
    }

    /** The patches for these pages add their activities, and can be left out. */
    private static boolean hasActivity(Class<?> activity) throws Exception {
        Application application = application();
        try {
            application.getPackageManager().getActivityInfo(
                    new ComponentName(application, activity), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static Object text(String value) throws Exception {
        return Class.forName(TEXTS).getMethod("d", String.class).invoke(null, value);
    }

    @SuppressLint("DiscouragedApi")
    private static Object icon(String name) throws Exception {
        // 0, for an icon that is not found, means no icon to Waze as well.
        int id = application().getResources().getIdentifier(name, "drawable", RESOURCE_PACKAGE);
        return Class.forName(ICONS).getMethod("i", Integer.class).invoke(null, id);
    }

    private static final class VehicleDropdownHandler implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Exception {
            switch (method.getName()) {
                case "Q":
                    return isVehicleDropdownSelected(application());
                case "S":
                    return true;
                case "R":
                    setVehicleDropdown((View) args[0], (Boolean) args[1]);
                    return null;
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return "VehicleDropdownHandler";
                default:
                    return null;
            }
        }
    }

    private static final class DebugToolsHandler implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Exception {
            switch (method.getName()) {
                case "Q":
                    return isConfigOn(DEBUG_TOOLS_CONFIG);
                case "S":
                    return true;
                case "R":
                    Class.forName(CONFIG_VALUE).getMethod("d", Object.class)
                            .invoke(config(DEBUG_TOOLS_CONFIG), args[1]);
                    return null;
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return "DebugToolsHandler";
                default:
                    return null;
            }
        }
    }

    private static final class RawGpsHandler implements InvocationHandler {
        /** The value that Waze has not confirmed yet, or null. Only used on the main thread. */
        private Boolean requested;

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Exception {
            switch (method.getName()) {
                case "Q":
                    return requested != null ? requested : isRawGpsShown();
                case "S":
                    return true;
                case "R":
                    set((Boolean) args[1]);
                    return null;
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return "RawGpsHandler";
                default:
                    return null;
            }
        }

        private void set(boolean shown) throws Exception {
            boolean isRunning = requested != null;
            if (shown == (isRunning ? requested : isRawGpsShown())) return;
            requested = shown;
            if (!isRunning) runCommand(true);
        }

        /**
         * The command is used instead of a change to the configuration, because Waze's map only
         * reads that when Waze starts.
         */
        private void runCommand(boolean canRetry) throws Exception {
            try {
                runSearchCommand(RAW_GPS_COMMAND, () -> {
                    try {
                        // The switch was used again in the meantime, or the configuration was
                        // changed without the map. The command then has to run a second time.
                        if (canRetry && isRawGpsShown() != requested) {
                            runCommand(false);
                            return;
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "Could not check the raw GPS location", t);
                    }
                    requested = null;
                });
            } catch (Exception e) {
                requested = null;
                throw e;
            }
        }
    }

    private static boolean isRawGpsShown() throws Exception {
        return isConfigOn(RAW_GPS_CONFIG);
    }

    private static Object config(String name) throws Exception {
        return Class.forName(CONFIG_VALUES).getField(name).get(null);
    }

    private static boolean isConfigOn(String name) throws Exception {
        return (Boolean) Class.forName(CONFIG_VALUE).getMethod("b").invoke(config(name));
    }

    /** Waze calls back on the main thread. */
    private static void runSearchCommand(String command, Runnable whenDone) throws Exception {
        Class<?> callback = Class.forName(CALLBACK);
        Class<?> search = Class.forName(SEARCH);
        search.getMethod("b", String.class, callback).invoke(WazeTypes.injected(SEARCH), command,
                Proxy.newProxyInstance(callback.getClassLoader(), new Class<?>[]{callback},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "invoke":
                                    whenDone.run();
                                    return WazeTypes.unit();
                                case "equals":
                                    return proxy == args[0];
                                case "hashCode":
                                    return System.identityHashCode(proxy);
                                case "toString":
                                    return "SearchCommandCallback";
                                default:
                                    return null;
                            }
                        }));
    }

    private static void setVehicleDropdown(View view, boolean enabled) throws Exception {
        // Written at once, because the restart stops the app before a write in the background is done.
        preferences(application()).edit().putBoolean(VEHICLE_DROPDOWN, enabled).commit();
        if (view != null && enabled != isVehicleDropdownEnabled()) {
            askToRestart(view.getContext(), "The change is saved.");
        }
    }

    static void askToRestart(Context context, String change) {
        try {
            new AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Restart Waze?")
                    .setMessage(change + " Waze shows it after a restart, which stops the current drive.")
                    .setPositiveButton("Restart", (dialog, button) -> restart(context))
                    .setNegativeButton("Later", null)
                    .show();
        } catch (Throwable t) {
            // The setting is saved and is used the next time Waze starts.
            Log.e(TAG, "Could not ask to restart", t);
        }
    }

    private static void restart(Context context) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launch == null) return;
        context.startActivity(Intent.makeRestartActivityTask(launch.getComponent()));
        Runtime.getRuntime().exit(0);
    }

    private static boolean isVehicleDropdownSelected(Context context) {
        return preferences(context).getBoolean(VEHICLE_DROPDOWN, true);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    /** The patched code that draws the map has no context to pass. */
    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    static Application application() throws Exception {
        Object application = Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null);
        if (application == null) throw new IllegalStateException("No application");
        return (Application) application;
    }
}
