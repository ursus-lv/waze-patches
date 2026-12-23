package app.template.patches.waze

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

private const val EXTENSION_CLASS = "Lapp/template/extension/waze/MapViewToggle;"

private const val BUTTON_PACK_CLASS = "Lcom/waze/main_screen/b/af;"

private val COMPATIBILITY_WAZE = Compatibility(
    name = "Waze",
    packageName = "com.waze",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0x34CCFF,
    // The class names used here are minified, so other versions need to be checked first.
    targets = listOf(AppTarget(version = "5.28.5.0"))
)

/**
 * Passes on the list of map buttons (music, sound, ...) each time Waze rebuilds it.
 */
private object ButtonListEmitFingerprint : Fingerprint(
    definingClass = "Lcom/waze/main_screen/b/z;",
    name = "emit",
    returnType = "Ljava/lang/Object;",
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
    }
}
