package app.template.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION_CLASS = "Lapp/template/extension/waze/PatchSettings;"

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
    returnType = "V",
    strings = listOf("com.waze.ui.main_menu.MainMenuActions (MainMenu.kt:237)"),
)

/** The icon of the "Settings" row. */
private const val SETTINGS_ICON =
    "Lcom/waze/design_components/b/d;->k:Lcom/waze/design_components/b/d;"

private const val MENU_ICON = "Lcom/waze/ab/a/a/a;"

/** Function0, the type of a Kotlin lambda without parameters. */
private const val FUNCTION0 = "Lg/h/a/a;"

/**
 * Whether this is the composable of a menu row: text, modifier, two booleans, color, icon,
 * description, tap action. Its class and name differ between the versions of Waze, and so does the
 * type of the description, which the patch does not change.
 */
private fun MethodReference.isMenuRow(): Boolean {
    val types = parameterTypes.map { it.toString() }
    return returnType == "V" && types.size == 11 &&
        types.take(6) == listOf(
            "Ljava/lang/String;", "Landroidx/compose/ui/Modifier;", "Z", "Z", "J", MENU_ICON
        ) &&
        types.drop(7) == listOf(FUNCTION0, "Landroidx/compose/runtime/Composer;", "I", "I")
}

@Suppress("unused")
val patchSettingsPatch = patch(
    name = "Patch settings",
    description = "Adds \"Ursus patch settings\" to the main menu of Waze. It only has the switches and pages of " +
        "the other selected patches.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WAZE)

    extendWith("extensions/extension.mpe")

    execute {
        // Add a row below "Settings". The registers still hold what the "Settings" row was drawn with,
        // and Waze sets all of them again for the next row.
        MainMenuRowsFingerprint.method.apply {
            val references = implementation!!.instructions.map {
                (it as? ReferenceInstruction)?.reference
            }
            val iconIndex = references.indexOfFirst { it?.toString() == SETTINGS_ICON }
            val rowIndex = iconIndex + references.drop(iconIndex.coerceAtLeast(0))
                .indexOfFirst { (it as? MethodReference)?.isMenuRow() == true }
            if (iconIndex < 0 || rowIndex < iconIndex) {
                throw PatchException("Could not find the settings row of Waze's main menu")
            }
            val menuRow = (references[rowIndex] as MethodReference).smali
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
                    check-cast v$action, $FUNCTION0
                    invoke-static/range { v$title .. v$last }, $menuRow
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
