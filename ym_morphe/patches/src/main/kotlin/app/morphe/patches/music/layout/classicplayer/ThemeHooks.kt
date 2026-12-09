package app.morphe.patches.music.layout.classicplayer

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode

private const val APP_THEME = "Lapp/morphe/extension/ym/AppThemeController;"

/** Inserts [instruction] immediately before every normal return of [method]. */
private fun hookAllReturns(method: MutableMethod, instruction: String) {
    val returns = method.implementation!!.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN_VOID }
        .map { it.index }
    check(returns.isNotEmpty()) { "Hook target has no normal return: $method" }
    // Insert back to front so earlier indices stay valid.
    returns.asReversed().forEach { index -> method.addInstruction(index, instruction) }
}

/**
 * Attaches the app-wide artwork theme controller to the running Music activity and re-applies the
 * themed chrome whenever the host overwrites it after `onCreate`.
 *
 * The controller needs a live `Activity` to walk the inflated view hierarchy, and `onCreate` is
 * the only place where one is guaranteed to exist before the first frame is drawn. The call is
 * inserted immediately before every normal return so it runs after `super.onCreate` and after the
 * activity's own `setContentView`, but still on every code path that finishes normally.
 */
internal fun installThemeHooks() {
    val onCreate = Fingerprint(
        definingClass = "Lcom/google/android/apps/youtube/music/activities/MusicActivity;",
        name = "onCreate",
        returnType = "V",
        parameters = listOf("Landroid/os/Bundle;"),
    ).method
    hookAllReturns(
        onCreate,
        "invoke-static/range {p0 .. p0}, $APP_THEME->attach(Landroid/app/Activity;)V",
    )

    // Resets `pivot_bar` to the app's grey TabLayout background after onCreate.
    val pivotBarReset = Fingerprint(
        definingClass = "Llmv;",
        name = "r",
        returnType = "V",
        parameters = emptyList(),
        filters = listOf(string("TAGmusic_onboarding_genre_selection")),
    ).method
    hookAllReturns(pivotBarReset, "invoke-static {}, $APP_THEME->reapplyChrome()V")

    // Repaints the window status bar color after onCreate.
    val statusBarReset = Fingerprint(
        definingClass = "Lqhb;",
        name = "d",
        returnType = "V",
        parameters = emptyList(),
        filters = listOf(
            methodCall(
                definingClass = "Landroid/view/Window;",
                name = "setStatusBarColor",
                returnType = "V",
                parameters = listOf("I"),
            ),
        ),
    ).method
    hookAllReturns(statusBarReset, "invoke-static {}, $APP_THEME->reapplyChrome()V")
}
