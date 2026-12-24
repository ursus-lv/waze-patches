package app.template.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXTENSION_CLASS = "Lapp/template/extension/waze/PatchSettings;"

private val COMPATIBILITY_WAZE = Compatibility(
    name = "Waze",
    packageName = "com.waze",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x34CCFF,
    // The class names used here are minified, so other versions need to be checked first.
    targets = listOf(AppTarget(version = "5.29.5.0"))
)

/**
 * Creates the main page of Waze's settings, with everything on it.
 */
internal object MainSettingsPageFingerprint : Fingerprint(
    definingClass = "Lcom/waze/settings/gf;",
    returnType = "Lcom/waze/settings/tree/f;",
    strings = listOf("settings_main", "SETTINGS_MAIN_SETTINGS"),
)

@Suppress("unused")
val patchSettingsPatch = patch(
    name = "Patch settings",
    description = "Adds a \"Patch settings\" page to the settings of Waze, with switches for " +
        "the vehicle icon dropdown, the raw GPS location and Waze's debug tools, and a link to " +
        "Waze's hidden developer settings. Also applies \"Vehicle icon dropdown\".",
    default = true
) {
    compatibleWith(COMPATIBILITY_WAZE)

    dependsOn(vehiclePillPatch)

    extendWith("extensions/extension.mpe")

    execute {
        MainSettingsPageFingerprint.method.apply {
            val returns = implementation!!.instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_OBJECT }
            val (index, instruction) = returns.singleOrNull()
                ?: throw PatchException("Could not find where Waze creates its settings page")
            val page = (instruction as OneRegisterInstruction).registerA

            addInstruction(
                index,
                "invoke-static/range { v$page .. v$page }, " +
                    "$EXTENSION_CLASS->addPage(Ljava/lang/Object;)V"
            )
        }
    }
}
