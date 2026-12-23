package app.template.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction

private const val EXTENSION_CLASS = "Lapp/template/extension/waze/MapViewToggle;"

private const val BUTTON_PACK_CLASS = "Lcom/waze/main_screen/b/af;"

private const val STATE_HOLDER_CLASS =
    "Lcom/waze/main_screen/audio_sdk_button/presentation/AudioSdkButtonStateHolder;"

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
 * Passes on the list of map buttons (music, sound, ...) each time Waze rebuilds it.
 */
private object ButtonListEmitFingerprint : Fingerprint(
    definingClass = "Lcom/waze/main_screen/b/z;",
    name = "emit",
    returnType = "Ljava/lang/Object;",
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
    description = "Adds a button next to the music and sound buttons that switches the map between 2D and 3D.",
    default = true
) {
    compatibleWith(COMPATIBILITY_WAZE)

    extendWith("extensions/extension.mpe")

    execute {
        ButtonListEmitFingerprint.method.apply {
            val instructions = implementation!!.instructions.toList()

            val buildListIndex = instructions.indexOfFirst {
                it.opcode == Opcode.INVOKE_STATIC &&
                    (it as ReferenceInstruction).reference.toString().startsWith("$BUTTON_PACK_CLASS->j(")
            }
            val result = instructions.getOrNull(buildListIndex + 1)
            if (buildListIndex < 0 || result?.opcode != Opcode.MOVE_RESULT_OBJECT) {
                throw PatchException("Could not find where Waze builds its map button list")
            }
            val register = (result as OneRegisterInstruction).registerA

            addInstructions(
                buildListIndex + 2,
                """
                    invoke-static { v$register }, $EXTENSION_CLASS->addButton(Ljava/util/List;)Ljava/util/List;
                    move-result-object v$register
                """
            )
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
