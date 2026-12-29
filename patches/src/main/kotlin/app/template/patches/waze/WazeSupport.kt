package app.template.patches.waze

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * The versions of Waze that all patches were checked with. Many class names in the patches are
 * minified, so another version needs to be checked first. The names that differ between these
 * versions are in the extension class WazeNames.
 */
internal val COMPATIBILITY_WAZE = Compatibility(
    name = "Waze",
    packageName = "com.waze",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x34CCFF,
    targets = listOf(
        AppTarget(version = "5.30.5.0", isExperimental = true, description = "Beta version of Waze"),
        AppTarget(version = "5.30.0.0", isExperimental = true),
        AppTarget(version = "5.29.5.0"),
    )
)

/** The method as it is written in smali. */
internal val MethodReference.smali
    get() = "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"
