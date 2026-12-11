package app.morphe.patches.music.layout.classicplayer

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.patch.stringOption

/** YouTube Music 9.30.53 player styling, shipped without the upstream patch collection. */
@Suppress("unused")
val classicPlayerPatch = patch(
    name = "ym_morphe",
    description = "Restyles the player and adds an optional artwork-based app theme.",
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

    val lowDataResume by booleanOption(
        key = "lowDataPlaybackResume",
        default = false,
        title = "前回の再生を少ない通信で再開する（実験的）",
        description = "端末のキューを一時停止で復元した場合、追加のサーバーキュー取得を省きます。",
    )
    val dataSavingDiagnostics by booleanOption(
        key = "dataSavingDiagnostics",
        default = false,
        title = "データ節約を診断する（開発用）",
        description = "通信を変更せず、先読みの制限と復元後のキュー取得について固定メッセージを記録します。",
    )

    val cacheDiagnostics by booleanOption(
        key = "cacheRetentionDiagnostics",
        default = false,
        title = "再生・キャッシュ診断（開発用）",
        description = "観測用ログだけを追加します。再生回数の記録やキャッシュ設定は変更しません。",
    )

    val experimentalRecording by booleanOption(
        key = "experimentalScopedPlayRecording",
        default = true,
        title = "曲別の再生回数を端末内に記録（実験的）",
        description = "対応する通常再生だけを記録します。音声の保持や通信設定は変更しません。",
    )

    val capacityRetention by booleanOption(
        key = "experimentalNativeCacheRetention",
        default = true,
        title = "よく聴く曲の標準キャッシュを優先保持（実験的）",
        description = "曲別の再生記録が必要です。標準キャッシュの容量不足時だけ削除候補を調整します。",
    )

    val cacheSavedIndicator by booleanOption(
        key = "cacheSavedIndicator",
        default = true,
        title = "ダウンロードアイコンを表示（実験的）",
        description = "優先保持で実際にキャッシュに残っている曲だけ、右上に三点ボタンと同じ24dp・同じ白の" +
            "ダウンロードアイコンを静的に表示します（点滅しません）。オフライン保存や通信量の削減を示すものではありません。",
    )

    val sharedCacheSupplierProbe by booleanOption(
        key = "sharedCacheSupplierProbe",
        default = false,
        title = "共有キャッシュ供給元を観測する（開発用）",
        description = "観測用の記録だけを追加します。キャッシュの内容・容量・選択結果は変更しません。",
    )

    val appWideThemeEngine by booleanOption(
        key = "appWideThemeEngine",
        default = false,
        title = "アプリ全体をジャケットデザインにする（新エンジン・実験的）",
        description = "従来のアプリ全体配色に代わり、ジャケットから4段階のパレットを作り、画面全体・ナビバー・ツールバーへ反映します。" +
            "ym_morphe プレイヤー設定で 0〜100% に調整できます（0% で無効）。実機では未検証です。",
    )

    val testCacheBudgetMiB by stringOption(
        key = "experimentalTestCacheBudgetMiB",
        default = "0",
        title = "テスト用キャッシュ上限 MiB（開発・クローン検証用、0=無効）",
        description = "0 以外を指定した場合のみ、標準キャッシュの容量上限を min(標準上限, 指定 MiB) に制限します。実機検証用クローン以外では 0 のままにしてください。",
    )

    execute {
        val capMiB = (testCacheBudgetMiB ?: "0").trim().toIntOrNull()
            ?: error("experimentalTestCacheBudgetMiB must be an integer 0..256")
        check(capMiB in 0..256) { "experimentalTestCacheBudgetMiB must be in 0..256" }

        if (sharedCacheSupplierProbe == true) {
            // The probe is mutually exclusive with every recording/retention hook and with the
            // test budget cap: it must only observe the shared cache supplier.
            check(cacheDiagnostics != true) {
                "sharedCacheSupplierProbe cannot be combined with cacheRetentionDiagnostics"
            }
            check(capMiB == 0) {
                "experimentalTestCacheBudgetMiB cannot be combined with sharedCacheSupplierProbe"
            }
            installSharedCacheSupplierProbe()
        } else {
            check(capacityRetention != true || experimentalRecording == true) {
                "Native cache retention requires scoped playback recording"
            }
            if (dataSavingDiagnostics == true) enableDataSavingDiagnostics()
            if (lowDataResume == true || dataSavingDiagnostics == true) {
                installLowDataPlaybackResumeHook(save = lowDataResume == true, diagnostics = dataSavingDiagnostics == true)
            }
            if (cacheDiagnostics == true) {
                installCacheRetentionDiagnosticHooks()
                installPlaybackRestoreDiagnosticHooks()
            }
            if (experimentalRecording == true) installScopedPlayRecordingHooks()
            if (experimentalRecording == true && (capacityRetention == true || cacheDiagnostics == true)) {
                installNativeCacheRetentionHooks(apply = capacityRetention == true)
            }
            if ((experimentalRecording == true && capacityRetention == true) || capMiB > 0) {
                installCacheBudgetHook(capMiB)
            }
            check(cacheSavedIndicator != true || (experimentalRecording == true && capacityRetention == true)) {
                "Cache download icon requires scoped playback recording and native cache retention"
            }
            if (cacheSavedIndicator == true) {
                enableRetentionHint()
                installCacheSavedIndicatorHook()
            }
        }
        installPlaybackPriorityHooks()
        installAudioVideoPillHooks()
        installArtworkPaletteHooks(appWideThemeEngine == true)
        installArtworkBitmapHooks()
        if (appWideThemeEngine == true) {
            // The restored engine walks the live view hierarchy and only recognises stock
            // ColorDrawable surfaces, so the drawable-wrapping theme hooks must not run.
            installThemeHooks()
        } else {
            installArtworkLithoHooks()
            installArtworkBackgroundHooks()
            installArtworkSurfaceResources()
        }
        // The Settings activity starts preference intents. Make our intent explicit at runtime
        // so it works with Android 14+ and with arbitrary cloned package names.
        Fingerprint(
            definingClass = "Lcom/google/android/apps/youtube/music/settings/SettingsCompatActivity;",
            name = "startActivity",
            returnType = "V",
            parameters = listOf("Landroid/content/Intent;"),
        ).method.addInstruction(
            0,
            "invoke-static {p0, p1}, Lapp/morphe/extension/ym/GradientSettingsActivity;->routeIntent(Landroid/app/Activity;Landroid/content/Intent;)V"
        )
        resourceXml("AndroidManifest.xml").use { manifest ->
            manifest.elements("application").first().appendChild("activity") {
                setAttribute("android:name", "app.morphe.extension.ym.GradientSettingsActivity")
                setAttribute("android:exported", "false")
                setAttribute("android:theme", "@android:style/Theme.Material.NoActionBar")
                appendChild("intent-filter") {
                    appendChild("action") { setAttribute("android:name", "app.morphe.extension.ym.GRADIENT_SETTINGS") }
                    appendChild("category") { setAttribute("android:name", "android.intent.category.DEFAULT") }
                }
            }
        }
        resourceXml("res/xml/settings_headers.xml").use { settings ->
            settings.root.appendChild("Preference") {
                setAttribute("android:key", "ym_morphe_gradient_settings")
                setAttribute("android:title", "ym_morphe プレイヤー設定")
                setAttribute("android:persistent", "false")
                appendChild("intent") { setAttribute("android:action", "app.morphe.extension.ym.GRADIENT_SETTINGS") }
            }
        }
        resourceXml("res/layout/watch_while_layout.xml").use { layout ->
            // Preserve the original zero elevation: raising the artwork above the scrims and
            // controls overrides WatchWhileLayout's state-dependent child drawing order.
            layout.root.setAttribute("yt:watchFragmentCornerRadiusMaximizedLarge", "8dp")
            layout.root.setAttribute("yt:watchFragmentCornerRadiusMaximizedMedium", "8dp")
            // The native background is hidden in minimized states and its Drawable is
            // inspected by the app. Keep it intact; insert our non-interactive layer
            // above it but below the scrims, artwork and controls for every state.
            val nativeBackground = layout.elementByAttribute("android:id", "@id/player_page_background")
            val playerPage = nativeBackground.parent ?: error("player background has no parent")
            check(nativeBackground.index >= 0) { "player background is not a direct child" }
            playerPage.insertChild(nativeBackground.index + 1, "app.morphe.extension.ym.ArtworkGradientView") {
                setAttribute("android:layout_width", "match_parent")
                setAttribute("android:layout_height", "match_parent")
                setAttribute("android:clickable", "false")
                setAttribute("android:focusable", "false")
                setAttribute("android:importantForAccessibility", "no")
            }
            val song = layout.elementByAttribute("android:id", "@id/current_song_view")
            song.setAttribute("android:paddingStart", "24dp")
            song.setAttribute("android:paddingEnd", "24dp")
            layout.elementByAttribute("android:id", "@id/contextual_menu")
                .setAttribute("android:src", "@drawable/yt_outline_experimental_overflow_horizontal_vd_theme_24")
            song.elementByAttribute("android:id", "@id/title")
                .apply {
                    setAttribute("android:textSize", "22sp")
                    setAttribute("android:textStyle", "bold")
                }
        }
        resourceXml("res/layout/playback_controls.xml").use { layout ->
            layout.elementByAttribute("android:id", "@id/time_bar").apply {
                setAttribute("android:paddingStart", "24dp")
                setAttribute("android:paddingEnd", "24dp")
            }
        }
    }
}
