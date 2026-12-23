package app.template.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

private const val EXTENSION_CLASS = "Lapp/template/extension/waze/VehiclePill;"

private const val IS_ENABLED =
    "Lapp/template/extension/waze/PatchSettings;->isVehicleDropdownEnabled()Z"

private const val PRE_DRIVE_CLASS = "Lcom/waze/main_screen/t/al;"
private const val MID_DRIVE_CLASS = "Lcom/waze/main_screen/p/ba;"
private const val PILL_VIEW_CLASS = "Lcom/waze/main_screen/g/c;"

/** The composable that draws the dropdown. */
private const val PILL_COMPOSABLE_CLASS = "Lcom/waze/main_screen/ab/a/p;"
private const val PILL_COMPOSABLE = "$PILL_COMPOSABLE_CLASS->" +
    "g(Lg/h/a/a;Landroidx/compose/ui/Modifier;Landroidx/compose/runtime/Composer;I)V"

/** Returns the colors of Waze's current theme, light or dark. */
private const val GET_COLORS = "Lcom/waze/uid/r;->" +
    "d(Landroidx/compose/runtime/Composer;)Lcom/waze/ui/q/a/e/a/a;"

private const val ALIGNMENT = "Landroidx/compose/ui/Alignment;"
private const val ALIGNMENT_COMPANION = "Landroidx/compose/ui/Alignment\$Companion;"
private const val MODIFIER = "Landroidx/compose/ui/Modifier;"
private const val BOX_SCOPE = "Landroidx/compose/foundation/layout/BoxScopeInstance;"

private val COMPATIBILITY_WAZE = Compatibility(
    name = "Waze",
    packageName = "com.waze",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x34CCFF,
    // The class names used here are minified, so other versions need to be checked first.
    targets = listOf(AppTarget(version = "5.29.5.0"))
)

/**
 * Draws what is over the map when no route is active, including the dropdown.
 */
internal object PreDriveOverMapFingerprint : Fingerprint(
    definingClass = PRE_DRIVE_CLASS,
    returnType = "V",
    strings = listOf(
        "com.waze.main_screen.pre_drive.PreDriveOverMapComponents (PreDriveScreen.kt:1028)"
    ),
)

/**
 * Decides if the dropdown is visible.
 */
internal object PillVisibilityFingerprint : Fingerprint(
    definingClass = PRE_DRIVE_CLASS,
    returnType = "Z",
    strings = listOf(
        "com.waze.main_screen.pre_drive.rememberVehicleTypePillVisibility (PreDriveScreen.kt:1299)"
    ),
)

/**
 * Draws what is over the map during a drive, below the navigation instructions.
 */
internal object MidDriveOverMapFingerprint : Fingerprint(
    definingClass = MID_DRIVE_CLASS,
    returnType = "V",
    strings = listOf(
        "com.waze.main_screen.mid_drive.MidDriveOverMapComponents (MidDriveScreen.kt:1002)"
    ),
)

/**
 * Draws the dropdown, on both screens.
 */
internal object PillComposableFingerprint : Fingerprint(
    definingClass = PILL_COMPOSABLE_CLASS,
    returnType = "V",
    strings = listOf(
        "com.waze.main_screen.vehicle_type_pill.presentation.VehicleTypePill (VehicleTypePill.kt:16)"
    ),
)

/**
 * Sets the text of the dropdown.
 */
internal object PillSetTextFingerprint : Fingerprint(
    definingClass = PILL_VIEW_CLASS,
    name = "d",
    returnType = "V",
    parameters = listOf("Ljava/lang/String;"),
)

/**
 * Called once, when the dropdown is created, and not for any other view.
 */
internal object PillCreatedFingerprint : Fingerprint(
    definingClass = PILL_VIEW_CLASS,
    name = "e",
    returnType = "V",
    parameters = listOf(),
)

private fun Method.references() = implementation!!.instructions.map {
    (it as? ReferenceInstruction)?.reference?.toString().orEmpty()
}

@Suppress("unused")
val vehiclePillPatch = patch(
    name = "Vehicle icon dropdown",
    description = "Always shows the vehicle dropdown at the top center of the map, also during a " +
        "drive, with an icon of the selected vehicle and the background of the other map buttons.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WAZE)

    extendWith("extensions/extension.mpe")

    execute {
        // Show the icon instead of the text. Another Waze view extends this one, so the original
        // code still runs for anything that is not the dropdown.
        mapOf(
            PillCreatedFingerprint to "setUp",
            PillSetTextFingerprint to "isSetUp",
        ).forEach { (fingerprint, check) ->
            fingerprint.method.addInstructions(
                0,
                """
                    invoke-static { p0 }, $EXTENSION_CLASS->$check(Landroid/widget/FrameLayout;)Z
                    move-result v0
                    if-eqz v0, :original
                    return-void
                    :original
                    nop
                """
            )
        }

        // Give the dropdown the colors of the other map buttons.
        PillComposableFingerprint.method.apply {
            val references = references()
            val instructions = implementation!!.instructions.toList()
            val startIndex = references.indexOfFirst {
                it.startsWith("Landroidx/compose/runtime/Composer;->startRestartGroup(")
            }
            // The first instruction after the check if anything has to be drawn. The one after it
            // sets a register, so that register is free here.
            val drawIndex = references.indexOfFirst { it.startsWith("Lcom/waze/ui/q/a/d/c;->") }
            val next = instructions.getOrNull(drawIndex + 1)
            if (startIndex < 0 || drawIndex < startIndex || next?.opcode != Opcode.CONST_4) {
                throw PatchException("Could not find where Waze draws the vehicle dropdown")
            }
            val composer = (instructions[startIndex + 1] as OneRegisterInstruction).registerA
            val free = (next as OneRegisterInstruction).registerA
            addInstructions(
                drawIndex + 1,
                """
                    invoke-static { v$composer }, $GET_COLORS
                    move-result-object v$free
                    invoke-static { v$free }, $EXTENSION_CLASS->setColors(Ljava/lang/Object;)V
                """
            )
        }

        PillVisibilityFingerprint.method.addInstructions(
            0,
            """
                invoke-static { }, $IS_ENABLED
                move-result v0
                if-eqz v0, :original
                return v0
                :original
                nop
            """
        )

        PreDriveOverMapFingerprint.method.apply {
            val references = references()
            val pillIndex = references.indexOfFirst {
                it.startsWith("Lcom/waze/main_screen/g/b/a/c;-><init>(ZLg/h/a/l;Lg/h/a/a;I)")
            }
            val getAlignment = "$ALIGNMENT_COMPANION->getBottomCenter()$ALIGNMENT"
            val alignmentIndex = references.take(pillIndex.coerceAtLeast(0)).lastIndexOf(getAlignment)
            if (alignmentIndex < 0) {
                throw PatchException("Could not find where Waze places the vehicle dropdown")
            }
            // The instruction after the call holds its result.
            val register =
                (implementation!!.instructions.elementAt(alignmentIndex + 1) as OneRegisterInstruction)
                    .registerA
            addInstructions(
                alignmentIndex + 2,
                """
                    invoke-static/range { v$register .. v$register }, $EXTENSION_CLASS->alignment(Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v$register
                    check-cast v$register, $ALIGNMENT
                """
            )

            // This parameter is told how much of the bottom of the map the dropdown covers, which
            // moves the map and the cards above it. At the top it must not do that.
            // Waze itself also passes null here, in landscape.
            addInstructions(
                0,
                """
                    invoke-static { }, $IS_ENABLED
                    move-result v0
                    if-eqz v0, :original
                    const/16 p7, 0x0
                    :original
                    nop
                """
            )
        }

        // Waze has no dropdown during a drive, so add one.
        MidDriveOverMapFingerprint.method.apply {
            val lastCallIndex = references().indexOfLast {
                it.startsWith("$MID_DRIVE_CLASS->m(ZZ") &&
                    it.endsWith("Landroidx/compose/runtime/Composer;I)V")
            }
            if (lastCallIndex < 0) {
                throw PatchException("Could not find where Waze draws over the map during a drive")
            }
            // The other registers of this call are not read again before they are overwritten.
            val call = implementation!!.instructions.elementAt(lastCallIndex) as FiveRegisterInstruction
            val composer = call.registerF
            val action = call.registerC
            val modifier = call.registerD
            val alignment = call.registerE
            val flags = call.registerG

            addInstructions(
                lastCallIndex + 1,
                """
                    invoke-static { }, $IS_ENABLED
                    move-result v$action
                    if-eqz v$action, :skip
                    sget-object v$action, $BOX_SCOPE->INSTANCE:$BOX_SCOPE
                    sget-object v$modifier, $MODIFIER->Companion:Landroidx/compose/ui/Modifier${'$'}Companion;
                    sget-object v$alignment, $ALIGNMENT->Companion:$ALIGNMENT_COMPANION
                    invoke-virtual { v$alignment }, $ALIGNMENT_COMPANION->getTopCenter()$ALIGNMENT
                    move-result-object v$alignment
                    invoke-virtual { v$action, v$modifier, v$alignment }, $BOX_SCOPE->align($MODIFIER$ALIGNMENT)$MODIFIER
                    move-result-object v$modifier
                    invoke-static { }, $EXTENSION_CLASS->pickerAction()Ljava/lang/Object;
                    move-result-object v$action
                    check-cast v$action, Lg/h/a/a;
                    const/4 v$flags, 0x0
                    invoke-static { v$action, v$modifier, v$composer, v$flags }, $PILL_COMPOSABLE
                    :skip
                    nop
                """
            )
        }
    }
}
