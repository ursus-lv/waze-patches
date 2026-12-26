package app.template.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction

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

/**
 * Draws the rows of Waze's main menu, such as Inbox and Settings.
 */
internal object MainMenuRowsFingerprint : Fingerprint(
    definingClass = "Lcom/waze/ui/n/ac;",
    returnType = "V",
    strings = listOf("com.waze.ui.main_menu.MainMenuActions (MainMenu.kt:237)"),
)

/** The icon of the "Settings" row. */
private const val SETTINGS_ICON =
    "Lcom/waze/design_components/b/d;->k:Lcom/waze/design_components/b/d;"

private const val MENU_ICON = "Lcom/waze/ab/a/a/a;"

/** The composable of a menu row: text, modifier, two booleans, color, icon, description, tap action. */
private const val MENU_ROW = "Lcom/waze/ab/a/a/g;->a(Ljava/lang/String;" +
    "Landroidx/compose/ui/Modifier;ZZJ${MENU_ICON}Lcom/waze/ab/a/a/j;Lg/h/a/a;" +
    "Landroidx/compose/runtime/Composer;II)V"

/** Whether the marketplace is on. Waze's server sets this. */
private const val MARKETPLACE_CONFIG = "Lcom/waze/config/ConfigValues;->" +
    "CONFIG_VALUE_COPILOT_MARKETPLACE_GALLERY_ENABLED:Lcom/waze/config/b;"

private const val MENU_CONFIGS_CLASS = "Lcom/waze/main_screen/f;"

/**
 * Tells the main menu if it has the marketplace when it is created.
 */
internal object MarketplaceValueFingerprint : Fingerprint(
    definingClass = MENU_CONFIGS_CLASS,
    name = "i",
    returnType = "Z",
    parameters = listOf(),
)

/**
 * Tells the main menu about later changes of that.
 */
internal object MarketplaceFlowFingerprint : Fingerprint(
    definingClass = MENU_CONFIGS_CLASS,
    name = "d",
    returnType = "Lkotlinx/coroutines/b/j;",
    parameters = listOf(),
)

/**
 * Checks for news in the marketplace, for the dot in the main menu.
 */
internal object MarketplaceNewsFingerprint : Fingerprint(
    definingClass = "Lcom/waze/copilot/a/bo;",
    name = "emit",
    returnType = "Ljava/lang/Object;",
)

/** Where a method reads if the marketplace is on. */
private fun Method.marketplaceIndex(): Int {
    val index = implementation!!.instructions.indexOfFirst {
        (it as? ReferenceInstruction)?.reference?.toString() == MARKETPLACE_CONFIG
    }
    if (index < 0) throw PatchException("Could not find where Waze checks if the marketplace is on")
    return index
}

@Suppress("unused")
val patchSettingsPatch = patch(
    name = "Patch settings",
    description = "Adds \"Ursus patch settings\" to the main menu of Waze, with switches for " +
        "the vehicle selection, the 2D/3D button, the Sidekicks marketplace, the raw " +
        "GPS location, debug logging and Waze's debug tools, and a link to Waze's hidden developer settings. " +
        "Also applies \"Vehicle icon dropdown\".",
    default = true
) {
    compatibleWith(COMPATIBILITY_WAZE)

    dependsOn(vehiclePillPatch)

    extendWith("extensions/extension.mpe")

    execute {
        // Add a row below "Settings". The registers still hold what the "Settings" row was drawn with,
        // and Waze sets all of them again for the next row.
        MainMenuRowsFingerprint.method.apply {
            val references = implementation!!.instructions.map {
                (it as? ReferenceInstruction)?.reference?.toString()
            }
            val iconIndex = references.indexOf(SETTINGS_ICON)
            val rowIndex = iconIndex +
                references.drop(iconIndex.coerceAtLeast(0)).indexOf(MENU_ROW)
            if (iconIndex < 0 || rowIndex < iconIndex) {
                throw PatchException("Could not find the settings row of Waze's main menu")
            }
            val row = implementation!!.instructions.elementAt(rowIndex) as RegisterRangeInstruction
            val title = row.startRegister
            // The color takes two registers.
            val icon = title + 6
            val action = title + 8
            val last = title + row.registerCount - 1

            addInstructions(
                rowIndex + 1,
                """
                    invoke-static { }, $EXTENSION_CLASS->menuTitle()Ljava/lang/String;
                    move-result-object v$title
                    invoke-static/range { v$icon .. v$icon }, $EXTENSION_CLASS->menuIcon(Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v$icon
                    check-cast v$icon, $MENU_ICON
                    invoke-static { }, $EXTENSION_CLASS->menuAction()Ljava/lang/Object;
                    move-result-object v$action
                    check-cast v$action, Lg/h/a/a;
                    invoke-static/range { v$title .. v$last }, $MENU_ROW
                """
            )
        }

        MarketplaceValueFingerprint.method.apply {
            marketplaceIndex()
            addInstructions(
                0,
                """
                    invoke-static { }, $EXTENSION_CLASS->isMarketplaceEnabled()Z
                    move-result v0
                    if-eqz v0, :original
                    return v0
                    :original
                    nop
                """
            )
        }

        MarketplaceFlowFingerprint.method.apply {
            marketplaceIndex()
            // A StateFlow that is always true.
            addInstructions(
                0,
                """
                    invoke-static { }, $EXTENSION_CLASS->isMarketplaceEnabled()Z
                    move-result v0
                    if-eqz v0, :original
                    sget-object v0, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;
                    invoke-static { v0 }, Lkotlinx/coroutines/b/cg;->b(Ljava/lang/Object;)Lkotlinx/coroutines/b/bk;
                    move-result-object v0
                    return-object v0
                    :original
                    nop
                """
            )
        }

        MarketplaceNewsFingerprint.method.apply {
            val instructions = implementation!!.instructions.toList()
            val start = marketplaceIndex()
            val index = start + instructions.drop(start).indexOfFirst { it.opcode == Opcode.MOVE_RESULT }
            if (index < start) throw PatchException("Could not find the value of the marketplace")
            val value = (instructions[index] as OneRegisterInstruction).registerA
            addInstructions(
                index + 1,
                """
                    invoke-static/range { v$value .. v$value }, $EXTENSION_CLASS->isMarketplaceEnabled(Z)Z
                    move-result v$value
                """
            )
        }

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
