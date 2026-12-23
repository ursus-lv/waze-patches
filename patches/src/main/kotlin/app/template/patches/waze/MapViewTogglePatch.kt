package app.template.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction20t
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction

private const val EXTENSION_CLASS = "Lapp/template/extension/waze/MapViewToggle;"

private const val PRE_DRIVE_CLASS = "Lcom/waze/main_screen/t/al;"
private const val MID_DRIVE_CLASS = "Lcom/waze/main_screen/p/ba;"

private const val STATE_HOLDER_CLASS =
    "Lcom/waze/main_screen/audio_sdk_button/presentation/AudioSdkButtonStateHolder;"

/** The composable that draws the compass. */
private const val DRAW_COMPASS_CLASS = "Lcom/waze/main_screen/b/d/f;"
private const val DRAW_COMPASS = "$DRAW_COMPASS_CLASS->b(Lcom/waze/main_screen/c/a/f;" +
    "Landroidx/compose/ui/Modifier;ZILandroidx/compose/runtime/Composer;I)V"

/** The composable that draws any map button. */
private const val DRAW_BUTTON = "Lcom/waze/ui/d/y;->f(Lcom/waze/ui/d/aa;" +
    "Landroidx/compose/ui/Modifier;Lcom/waze/ui/d/x;JLg/h/a/a;Lg/h/a/a;Lg/h/a/q;" +
    "Landroidx/compose/runtime/Composer;II)V"

/** Position of the long press action in the registers of that call. The long before it takes two. */
private const val LONG_PRESS_REGISTER_OFFSET = 6

private val COMPATIBILITY_WAZE = Compatibility(
    name = "Waze",
    packageName = "com.waze",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x34CCFF,
    // The class names used here are minified, so other versions need to be checked first.
    targets = listOf(AppTarget(version = "5.29.5.0"))
)

/**
 * Draws the compass.
 */
private object CompassFingerprint : Fingerprint(
    definingClass = DRAW_COMPASS_CLASS,
    returnType = "V",
    strings = listOf("com.waze.main_screen.compass.presentation.Compass (Compass.kt:48)"),
)

/**
 * Draws the column of buttons that holds the compass in portrait, when no route is active.
 */
private object PreDrivePortraitFingerprint : Fingerprint(
    definingClass = PRE_DRIVE_CLASS,
    returnType = "V",
    strings = listOf("com.waze.main_screen.pre_drive.PortraitPreDrive (PreDriveScreen.kt:621)"),
)

/**
 * Draws the screen with the compass in portrait, during a drive.
 */
private object MidDrivePortraitFingerprint : Fingerprint(
    definingClass = MID_DRIVE_CLASS,
    strings = listOf(
        "com.waze.main_screen.mid_drive.PortraitMidDrive.<anonymous> (MidDriveScreen.kt:255)"
    ),
)

/**
 * Draws the music button, and also the button that this patch adds.
 */
private object AudioButtonFingerprint : Fingerprint(
    definingClass = "Lcom/waze/main_screen/b/b/f;",
    returnType = "V",
    strings = listOf(
        "com.waze.main_screen.button_pack.audio_sdk_button.AudioSdkButtonV1 (AudioSdkButtonV1.kt:37)"
    ),
)

@Suppress("unused")
val mapViewTogglePatch = patch(
    name = "2D/3D map button",
    description = "Adds a button under the compass that switches the map between 2D and 3D.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WAZE)

    extendWith("extensions/extension.mpe")

    execute {
        // Waze skips the compass if it is turned off. The button must stay, so instead Waze always
        // goes on to the compass, and the compass itself draws nothing if it is off.
        CompassFingerprint.method.addInstructions(
            0,
            """
                if-nez p0, :original
                return-void
                :original
                nop
            """
        )

        mapOf(
            PreDrivePortraitFingerprint to "drawInColumn",
            MidDrivePortraitFingerprint to "drawBelow",
            PreDriveOverMapFingerprint to "drawBelowInLandscape",
            MidDriveOverMapFingerprint to "drawBelowInLandscape",
        ).forEach { (fingerprint, draw) ->
            fingerprint.method.apply {
                val instructions = implementation!!.instructions.toList()
                val compassIndex = instructions.indexOfFirst {
                    (it as? ReferenceInstruction)?.reference?.toString() == DRAW_COMPASS
                }
                if (compassIndex < 0) throw PatchException("Could not find where Waze draws the compass")
                val call = instructions[compassIndex] as RegisterRangeInstruction
                val first = call.startRegister
                val last = first + call.registerCount - 1

                val checkIndex = instructions.take(compassIndex).indexOfLast {
                    it.opcode == Opcode.IF_NEZ && (it as OneRegisterInstruction).registerA == first
                }
                if (checkIndex < 0) throw PatchException("Could not find where Waze skips the compass")

                addInstructions(
                    compassIndex + 1,
                    """
                        invoke-static/range { v$first .. v$last }, $EXTENSION_CLASS->$draw(Ljava/lang/Object;Ljava/lang/Object;ZILjava/lang/Object;I)V
                    """
                )
                val target = (instructions[checkIndex] as BuilderOffsetInstruction).target
                replaceInstruction(checkIndex, BuilderInstruction20t(Opcode.GOTO_16, target))
            }
        }

        // Waze's long press action asks to hide the audio player. The added button must not do that.
        AudioButtonFingerprint.method.apply {
            val instructions = implementation!!.instructions.toList()
            fun indexOfCall(reference: String) = instructions.indexOfFirst {
                (it as? ReferenceInstruction)?.reference?.toString() == reference
            }

            val getStateIndex =
                indexOfCall("$STATE_HOLDER_CLASS->getState()Lkotlinx/coroutines/b/cd;")
            val drawIndex = indexOfCall(DRAW_BUTTON)
            if (getStateIndex < 0 || drawIndex < getStateIndex) {
                throw PatchException("Could not find where Waze draws the music button")
            }
            val holder = (instructions[getStateIndex] as FiveRegisterInstruction).registerC
            val longPress = (instructions[drawIndex] as RegisterRangeInstruction).startRegister +
                LONG_PRESS_REGISTER_OFFSET

            addInstructions(
                drawIndex,
                """
                    invoke-static { v$holder, v$longPress }, $EXTENSION_CLASS->longPressAction(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v$longPress
                    check-cast v$longPress, Lg/h/a/a;
                """
            )
        }
    }
}
