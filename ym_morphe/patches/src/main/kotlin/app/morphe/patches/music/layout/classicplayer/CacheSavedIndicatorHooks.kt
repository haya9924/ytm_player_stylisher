package app.morphe.patches.music.layout.classicplayer

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode

private const val INDICATOR = "Lapp/morphe/extension/ym/CacheSavedIndicator;"
private const val PAGE = "Lcom/google/android/apps/youtube/music/watchpage/ui/WatchWhileLayout;"

/**
 * Attaches the cache-saved hint to the inflated player page.
 *
 * <p>Runs as the last statement of the host's own `WatchWhileLayout.onFinishInflate()`, i.e. after
 * every `findViewById` lookup, listener registration, animator and `post()` call the host makes
 * there, so no native instruction index shifts and every native registration keeps its order. The
 * hint only holds the page in a weak map and only draws into the page's overlay.
 */
internal fun installCacheSavedIndicatorHook() {
    val inflate = Fingerprint(
        definingClass = PAGE,
        name = "onFinishInflate",
        returnType = "V",
        parameters = emptyList(),
        filters = listOf(string("translationY")),
    ).method
    val body = inflate.implementation!!.instructions
    val returns = body.indices.filter { body[it].opcode == Opcode.RETURN_VOID }
    check(returns.size == 1 && returns.single() == body.lastIndex) {
        "Cache-saved indicator: unsupported onFinishInflate epilogue (${returns.size} returns)"
    }
    check(body.any { (it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)
        ?.reference?.toString() == "$PAGE->findViewById(I)Landroid/view/View;" }) {
        "Cache-saved indicator: onFinishInflate no longer resolves its views"
    }
    // Replace the terminal return instead of inserting before it, so any branch that targets the
    // epilogue still reaches it: the hint runs last and the host still returns.
    inflate.replaceInstruction(body.lastIndex,
        "invoke-static/range {p0 .. p0}, $INDICATOR->attach(Landroid/view/View;)V")
    inflate.addInstruction(body.lastIndex + 1, "return-void")
}

/**
 * Switches the mark on at startup. Only builds that installed the hook call this, so an
 * observe-only build can never claim that the cache is holding a track.
 */
internal fun enableRetentionHint() {
    val startup = Fingerprint(definingClass = "Ljbg;", name = "onCreate", returnType = "V",
        parameters = emptyList()).method
    startup.addInstruction(0,
        "invoke-static {}, Lapp/morphe/extension/ym/NativeCacheRetention;->enableRetentionHint()V")
}
