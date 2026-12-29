package app.template.extension.waze;

import android.annotation.SuppressLint;
import android.app.Application;

/**
 * Chooses between the names of the supported versions of Waze.
 *
 * Waze's names are minified again for each version, and some of them change. All other names in this
 * extension are the same in Waze 5.29.5.0, 5.30.0.0 and 5.30.5.0. A version that was not checked gets the names
 * of the newest one.
 */
final class WazeNames {
    private static final boolean IS_5_29 = version().startsWith("5.29.");

    private WazeNames() {
    }

    /** The first name is for Waze 5.29.5.0, the second one for 5.30.0.0 and 5.30.5.0. */
    static String pick(String for529, String for530) {
        return IS_5_29 ? for529 : for530;
    }

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static String version() {
        try {
            // Not from PatchSettings, whose own names come from here and would be chosen too early.
            Application application = (Application) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            return String.valueOf(application.getPackageManager()
                    .getPackageInfo(application.getPackageName(), 0).versionName);
        } catch (Exception e) {
            throw new IllegalStateException("Could not read the version of Waze", e);
        }
    }
}
