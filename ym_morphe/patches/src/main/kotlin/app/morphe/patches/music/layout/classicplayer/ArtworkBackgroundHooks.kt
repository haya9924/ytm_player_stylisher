package app.morphe.patches.music.layout.classicplayer

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction

private const val ARTWORK_THEME = "Lapp/morphe/extension/ym/ArtworkTheme;"
private const val TAB_STRIP = "Lcom/google/android/material/tabs/TabLayout;"
private const val SET_BACKGROUND = "$TAB_STRIP->setBackgroundColor(I)V"

/**
 * `TabLayout.setBackgroundColor` at runtime replaces the XML artwork background, so the pivot bar
 * and the in-app tab strips fell back to their stock grey/black after the first layout pass.
 * Route those calls through a wrapper that keeps the same stock color but draws it from the
 * palette (role 1, CHROME).
 */
internal fun installArtworkBackgroundHooks() {
    /**
     * Replace every `TabLayout.setBackgroundColor(color)` of the method. The receiver is already a
     * View and the color is already in a register, so no register is added, moved or widened.
     */
    fun rewriteBackgroundCalls(method: MutableMethod, expected: Int) {
        val instructions = method.implementation?.instructions?.toList()
            ?: error("Missing ${method.name} implementation")
        val calls = instructions.withIndex().filter { (_, instruction) ->
            (instruction as? ReferenceInstruction)?.reference?.toString() == SET_BACKGROUND
        }
        check(calls.size == expected) {
            "Expected $expected tab strip background calls in ${method.definingClass}->${method.name}, " +
                "found ${calls.size}"
        }
        for ((index, instruction: Instruction) in calls) {
            check(instruction.opcode == Opcode.INVOKE_VIRTUAL) { "Unsupported tab strip call" }
            check(instruction is FiveRegisterInstruction && instruction.registerCount == 2) {
                "Unsupported tab strip registers"
            }
            val call = instruction as FiveRegisterInstruction
            check(call.registerC < 16 && call.registerD < 16) { "Tab strip call needs a two-register format" }
            method.replaceInstruction(
                index,
                "invoke-static {v${call.registerC}, v${call.registerD}}, " +
                    "$ARTWORK_THEME->applyChromeSurfaceBackground(Landroid/view/View;I)V",
            )
        }
    }

    // The pivot bar is a runtime-colored TabLayout inside the player page.
    val pivot = Fingerprint(
        definingClass = "Llmv;", name = "r", returnType = "V", parameters = emptyList(),
        filters = listOf(
            methodCall(definingClass = TAB_STRIP, name = "setBackgroundColor", returnType = "V", parameters = listOf("I")),
        ),
    ).method
    check(pivot.implementation!!.registerCount >= 2 && pivot.getInstruction(0).opcode == Opcode.IGET_OBJECT) {
        "Unsupported pivot bar method"
    }
    rewriteBackgroundCalls(pivot, 2)

    // TabbedView styles its own header tabs and exposes a setter for a strip color.
    fun tabbedView(name: String, parameters: List<String>, expected: Int) {
        val method = Fingerprint(
            definingClass = "Lcom/google/android/apps/youtube/music/ui/tabs/TabbedView;",
            name = name, returnType = "V", parameters = parameters,
            filters = listOf(
                methodCall(definingClass = TAB_STRIP, name = "setBackgroundColor", returnType = "V", parameters = listOf("I")),
            ),
        ).method
        check(method.implementation!!.registerCount >= 2 && method.getInstruction(0).opcode == Opcode.IGET_OBJECT) {
            "Unsupported TabbedView.$name"
        }
        rewriteBackgroundCalls(method, expected)
    }
    tabbedView("D", listOf(TAB_STRIP), expected = 1)
    tabbedView("z", listOf("I"), expected = 1)
}
