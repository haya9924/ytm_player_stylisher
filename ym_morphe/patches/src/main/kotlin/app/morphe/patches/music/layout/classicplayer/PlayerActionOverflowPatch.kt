package app.morphe.patches.music.layout.classicplayer

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml

/** The extension shared by the ym_morphe patches. */
internal val ymPlayerExtensionPatch = patch {
    extendWith("extensions/ym.mpe")
}

@Suppress("unused")
val playerActionOverflowPatch = patch(
    name = "Move player action buttons into menu",
    description = "Collapses the fullscreen player's action row and opens it from the three-dot menu.",
    default = false,
) {
    compatibleWith(
        Compatibility(
            name = "YouTube Music",
            packageName = "com.google.android.apps.youtube.music",
            apkFileType = ApkFileType.APK_REQUIRED,
            targets = listOf(AppTarget(version = "9.30.53", minSdk = 26)),
        )
    )

    dependsOn(ymPlayerExtensionPatch)

    execute {
        installPlayerActionMenuHook()
        resourceXml("res/layout/watch_while_layout.xml").use { layout ->
            val matches = layout.elements()
                .filter { it.attribute("android:id") == "@id/video_action_bar" }
                .toList()
            check(matches.size == 1) {
                "Player action row: expected one @id/video_action_bar, found ${matches.size}"
            }
            val actionBar = matches.single()
            check(actionBar.tag == "FrameLayout") {
                "Player action row: @id/video_action_bar is ${actionBar.tag}, not FrameLayout"
            }
            actionBar.tag = "app.morphe.extension.ym.PlayerActionRow"
        }
    }
}
