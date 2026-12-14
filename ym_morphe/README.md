# ym_morphe：プレイヤーデザイン変更パッチ

## 成果物
- **パッチバンドル**: `output/ym_morphe.mpp`（未署名）
- ビルド元: `ym_morphe/`
- 公式 GmsCore support との併用検証 APK: `output/ym_morphe-combined-test-unsigned.apk`（未署名・インストール不可）
- パッチ適用結果: `output/ym_morphe-combined-report.json`

バンドルには `ym_morphe` と `Move player action buttons into menu` の 2 件を収録しています。公式 Morphe Patches のパッチ・拡張は含みません。両者が共有するプレイヤー用コードだけを `extensions/ym.mpe` として同梱しています。

## 対象・方針
- 保存済み YouTube Music 9.30.53（arm64-v8a）専用。
- 参考画像の赤枠・矢印は表示しない。
- ジャケットに控えめな角丸。全画面から縮小中、ミニプレイヤーまで、背景はテーマ色とぼかしたジャケット画像の混合。
- パッチはデフォルト無効。

## ジャケットの色をアプリ全体に反映

YouTube Music の設定 → **ym_morphe プレイヤー設定** → **アプリ全体のテーマへのジャケット色反映度** を 0% より上にしてください（初期設定は 0%、再起動不要。以前の「ジャケットの色をアプリ全体に反映」スイッチをオンにしていた場合は 100% から始まります）。再生中のジャケットの配色に合わせて、ホーム・探索・ライブラリ・検索・作品ページ・設定などの背景、ナビゲーションバーやメニューの色が変わります。画面の背景とバー・メニューは少し異なる色にし、プレイヤーより落ち着いた配色にしています。画像やボタンの意味を示す色は変更しません。0%、または再生中のジャケット色がないときは標準の配色に戻ります。

反映度は 0〜100% で調整でき、0% にすると塗装をやめて標準の配色に戻ります。プレイヤー背景の「ジャケット色への寄せ具合」とは別の、アプリ全体用のスライダーです。

1.6.1 の修正で、次の箇所も同じ配色に追従します。

- ホーム上部の背景グラデーションとスクリム、アプリバー
- 作品ページのヘッダー（スクリム・アラート帯を含む）
- 実行時に `TabLayout.setBackgroundColor` で塗り直されるピボットバーとタブ列（再生中も灰色に戻りません）
- ポップアップメニュー、`MyListPopupMenu`、MediaRouter のダイアログ、コンテキストメニュー／シート系の背景
- 各 Activity のウィンドウ背景と、不透明なステータスバー・ナビゲーションバー
- Litho の暗い無彩色塗り（黒・`#1d1d1d`・`#212121` など）。明るさに応じて背景・バー・メニューの3段階に割り当てます

曲の切り替えやローダーの差し替えでジャケットが変わると、前の曲の色とぼかしは破棄されます。テーマをオフにすると、保持していた標準色へ戻します。

白や明るいジャケットでは、背景の明るさを抑えて、白い曲名・アーティスト名や操作アイコンを読みやすくします。ジャケット画像そのものは暗くなりません。この補正はアプリ全体の配色をオフにしていても働きます。既存の 0〜100% スライダーは、プレイヤーに表示するぼかしの割合だけを調整します。

白いジャケットでの表示、色の切り替え、設定をオフにしたときの復帰は Android 13 の検証用アプリで確認しています。YouTube Music 9.30.53 の APK には適用し、配色リソースと DEX フックを検査しています。本体の再生・画面操作は arm64 実機で未確認です。

## アプリ全体をジャケットデザインにする（新エンジン・実験的）

Morphe でパッチを適用するときに **アプリ全体をジャケットデザインにする（新エンジン・実験的）** を選ぶと、上の実装に代えて、別実装のアプリ全体テーマを使います（初期状態では未選択）。設定画面の構成は同じで、反映度スライダーも共通です。

- 再生中のジャケットの 32×32 サンプルから、彩度の高い色域を選んで上・中・下・ナビゲーションバーの4段階パレットを作ります。ホームのアンビエント背景は反映度に応じて弱め、ツールバー・タブ列・作品ページのヘッダー・スクリムなどは同じ色系に揃えます。
- YouTube Music の設定 → **ym_morphe プレイヤー設定** → **アプリ全体のテーマへのジャケット色反映度**（0〜100%、初期値 100%）で強さを変えられます。0% にすると標準の黒背景へ戻ります。再起動は不要です。
- このオプションを選ぶと、リソースを差し替える配色フック（Litho・`TabLayout`・XML の背景）は無効になり、新しいエンジンが表示中の View 階層を直接塗ります。そのため、ポップアップメニューやダイアログなど、従来実装が個別に追従していた一部の画面は対象外です。
- プレイヤー側（ぼかし背景・白いジャケットでの文字の読みやすさ）は従来どおり動作します。作品ページの本文やポップアップメニューなど、View 階層の走査では届かない一部のサーフェスは対象外です。
- SM-S942Q（Android 17、クローンパッケージ）で確認済み：ホーム・検索・ライブラリの背景、ツールバー、下部タブ、ナビゲーションバーがジャケット色に追従し、曲を変えると配色も変わります。設定の反映度は 100% / 50% / 0% とも即時反映され、0% では画面遷移後も標準の黒背景に戻ります（既定のオプション無効時に変化がないことも確認）。

## 音声・動画の切り替えボタンを非表示
YouTube Music の設定から「ym_morphe プレイヤー設定」を開き、「音声・動画の切り替えボタンを非表示」をオンにしてアプリを再起動してください。初期設定はオフです。表示を戻すにはオフにして再起動してください。プレイヤー上部のボタンだけを隠し、再生モードは変更しません。1.6.1 では中央の余白を残し、折りたたみボタンと三点メニューが左右の端から内側へ寄らないように修正しました。

9.30.53 へのパッチ適用と、切り替えボタンを取得する全3か所のフックを検証済みです。Android 13 の x86_64 エミュレーターでは、同じ設定画面と非表示処理を使う検証用アプリで設定保存・非表示・再表示を確認しました（画像は `output/screenshots/`）。YouTube Music 本体は arm64-v8a 専用のため、このエミュレーターにはインストールできませんでした。

## 再生優先（1.6.0）
「ym_morphe プレイヤー設定」に初期オフの実験的なスイッチを追加。準備・バッファリング・シーク中に別曲の新規先読みを最長 15 秒控え、再生開始後は最大 3 秒で解除します。画像やログの制御ではありません。詳細・副作用・検証範囲は [NETWORK_PRIORITY.md](NETWORK_PRIORITY.md) を参照してください。実機での動作・改善量は未確認です。

## アクションバーを三点メニューに移す
Morphe で YouTube Music 9.30.53 にパッチを適用するときに、**Move player action buttons into menu** を選択してください（初期状態では未選択）。デザイン変更パッチ `ym_morphe` は不要です。

全画面プレイヤーで、右上の **⋯ →「曲の操作」** を選ぶと、高評価・歌詞・保存など、その曲に用意されている純正ボタンが元の位置に一時的に開きます。ボタンは複製しないため、利用可否や実行される操作は YouTube Music のままです。**「操作ボタンを閉じる」** で再びたためます。曲の変更で操作行が作り直されると閉じます。**「標準メニュー」** は純正の三点メニューを開きます。操作できるボタンがないときは、三点ボタンから直接、純正メニューを開きます。

公式の **Hide music action buttons** とは別機能です。公式側の「アクションバーを非表示」がオンの場合は操作ボタン自体が生成されないため、このパッチでも表示されません。三点メニューから使いたい場合は、公式側の全体非表示をオフにしてください。個別に隠したボタンは引き続き表示されません。

9.30.53 の APK への単独適用と、`ym_morphe`、公式 Hide、GmsCore support との各併用適用を確認しました。Android エミュレーターでは検証用アプリで操作行の開閉、元ボタンのタップ、空・無効時の標準メニューへのフォールバック、曲変更後の操作行の切り替えを確認しました。YouTube Music 本体の実機操作は未確認です。

`Move player action buttons into menu` は `PlayerActionOverflowPatch.kt` が担当し、共有拡張 `ymPlayerExtensionPatch` に依存します。`ym_morphe` も同じ拡張に依存するため、どちらか一方だけを選んでも `extensions/ym.mpe` は 1 回だけ適用されます。

## キャッシュ保持と上限設定・データ削減量プレビュー
「ym_morphe プレイヤー設定」に「音声キャッシュの優先保持と上限設定」を追加しました。よく聴く曲の音声キャッシュを容量不足時の自動削除から優先的に守るスイッチ（初期オン）と、キャッシュ上限（`0`＝標準／アプリ任せ、16〜2048 MB、プリセット 標準・128・256・512・1024・2048 MB）を設定できます。`16〜2048` を指定すると、ホストの標準キャッシュ上限を指定値（MiB → バイト換算、テスト用 cap オプション有効時は小さい方）に置き換えます。`0` のままなら標準の上限を維持します。

同じ画面で、優先保持の基準（保持に必要な再生回数 1〜999回、最低再生時間 1〜3600秒、曲の長さに対する割合 1〜100%、初期値 2回・30秒・50%）も変更できます。1回と数える時間は、設定した秒数と曲長×割合の短い方です。曲長が不明なら秒数だけを使います。設定は5項目まとめて保存され、保存直後にメモリ上へも適用されます。

保存前に確認できる**推測データ削減量プレビュー**を追加しました。実効上限・収容曲数目安・優先保持による節約・1回のカウント基準・試算根拠・警告を、入力のたびに再計算して表示します。キャッシュ上限ごとの削減量を比較する棒グラフ（`CacheSavingsChartView`）も同じカードに表示します。実測テレメトリ（現在のキャッシュ使用量・音声曲数と容量・起動後に優先保護した回数・記録済みの再生回数・空き容量）はバックグラウンドで読み込みます。表示はすべて推測値で、実際の通信削減量やオフライン保存を保証するものではありません（有効期限切れ・OS のキャッシュ掃除・動画再生は対象外）。

曲別の再生回数の記録と優先保持は既定オンになりました。テスト用の上限指定 `experimentalTestCacheBudgetMiB` は既定 `0`（無効）のままです。記録はアカウント・曲・再生セッションを端末内ランダムキーで HMAC 化して保存し、生の ID は保存しません。DEX で特定した本体接続候補と残る実機確認は [CACHE_RETENTION.md](CACHE_RETENTION.md) を参照してください。

## 保存済みキャッシュのダウンロードアイコン（実験的）

Morphe でパッチを適用するときに **ダウンロードアイコンを表示（実験的）** を選ぶと、優先保持で実際にキャッシュに残っている曲の目印として、全画面プレイヤーの右上、三点ボタンと同じ高さで、そのすぐ左に白いダウンロードアイコンを表示します。以前は既定オフの任意機能でしたが、現在はパッチオプションの既定でオンになっています。印が出るのは、その曲が「よく聴く曲」の基準を満たし、優先保持によって実際にキャッシュに残っているときだけです。キャッシュから出てきただけの曲や、基準を満たしていない曲では表示しません。曲全体のオフライン保存やダウンロード完了、通信量の削減量を示すものではありません。

印は YouTube Music の `yt_fill_download`（下向き矢印＋下の短い横棒）と同じパスを、隣の三点・キャスト・シェブロンと同じ白で描いた静的なアイコンで、バッジやピルではありません。三点ボタンと同じ 24dp のアイコン枠で、そのアイコン枠のすぐ左（キャストと三点のアイコンの間の 24dp の隙間）に描くため、ボタン列にもう 1 つアイコンが並んだように見えます。点滅もフェードもせず（点滅しない）、保持が続く間は同じ形のまま表示されます。行の他のボタンの描画領域と重なる場合や、画面内に収まらない場合は何も描きません。

このオプションには **曲別の再生回数を端末内に記録（実験的）** と **よく聴く曲の標準キャッシュを優先保持（実験的）** の両方が必要です。三点ボタンそのものは置き換えず、ボタン列の位置・順序・タップ対象も変えません（プレイヤーページの非操作オーバーレイに描画します）。表示条件と確認内容は [CACHE_RETENTION.md](CACHE_RETENTION.md) の「保存済みマークをダウンロードアイコンへ置換」を参照してください。エミュレーター用の検証 APK（`tests/emulator/cache-icon`）に加え、SM-S942Q（arm64、480dpi）で**公式パッチ 2.5.0 の推奨セットと同時適用**して、三点ボタンの左 24dp に同じ白・同じ大きさで表示され、点滅せず、対象外の曲では出ないことを確認済みです。公式 2.5.0 と併用するには、このリポジトリの依存を公式と同じ patches-library 2.3.3 / patcher 2.8.2 / settings plugin `software.morphe.patches` 2.3.0 に合わせてビルドしてください。

## 実装
- `ym_morphe/patches/src/main/kotlin/app/morphe/patches/music/layout/classicplayer/ClassicPlayerPatch.kt`
  - ジャケット角丸 8dp。CardView の elevation は元の 0dp のまま。1.3.0 の 8dp はコントロールや暗幕を背面に隠す可能性があるため削除。
  - 曲情報の水平余白 24dp、曲名 22sp 太字、シークバー余白
  - 上部メニューを横三点アイコンに変更
  - `player_page` 直下で、元の `player_page_background` の直後、scrim や操作部の手前に非操作の背景 View を追加。ホストが非表示化・型参照する元の背景は変更しない。
  - 1.3.0 の `ryc.B()` への補間変更は他の画面状態にも影響し得るため削除し、元の計算を維持。
  - `installArtworkBackgroundHooks()` で `TabLayout.setBackgroundColor` を配色ラッパーへ差し替え。
- `ym_morphe/patches/src/main/kotlin/app/morphe/patches/music/layout/classicplayer/ThemeHooks.kt`
  - 任意のパッチオプション **アプリ全体をジャケットデザインにする（新エンジン・実験的）** が有効なときだけ `installThemeHooks()` を呼ぶ。`MusicActivity.onCreate` の全正常リターンで `AppThemeController.attach(Activity)` を、`Llmv;.r()V`（`TAGmusic_onboarding_genre_selection` で特定）と `Lqhb;.d()V` の全正常リターンで `AppThemeController.reapplyChrome()` を呼ぶ。
- `ym_morphe/extensions/ym/src/main/java/app/morphe/extension/ym/AppThemeController.java`
  - 以前の作業ツリー（`archive/theme-assimilation`、未マージのまま削除）から復元したアプリ全体テーマの実行時エンジン。表示中の View 階層を1回走査し、`watch_while_layout_wrapper`・`pivot_bar`・ナビゲーションバー・`background_scrim`・ツールバー・作品ページのヘッダーなどを4段階のパレットで塗る。`WeakHashMap` で元の背景・alpha・tint を保持し、反映度を 0% にするとすべて戻す。最後に取得したパレットは保存され、再生を止めても新しいジャケットが来るまで（または 0% にするまで）維持される。
  - ジャケットの 32×32 生サンプルは `ArtworkTheme` から `updatePalette(...)` で受け取る。以前の色は `last_theme_*_color` に保存し、コールドスタート時に復元する。
  - このエンジンが有効な間は `ArtworkTheme` 側のアプリ全体配色（`canvas`/`chrome`/`raised`）と、Litho・`TabLayout`・XML 背景の差し替えフックは無効になり、二重塗りを避ける。
- `ym_morphe/extensions/ym/src/main/java/app/morphe/extension/ym/ArtworkThemeColors.java`
  - Android 非依存の純 Java 色計算。彩度加重の36色相バケットから4段階パレットを作る `extractAppPalette(...)`、0〜100% の強度補間 `applyAppThemeStrength(...)`、暗い無彩色サーフェスの判定 `isDarkNeutralSurface(...)` など。`tests/java/.../ArtworkThemeColorsTest.java` で検証。
- `ym_morphe/patches/src/main/kotlin/app/morphe/patches/music/layout/classicplayer/PlayerActionOverflowPatch.kt`
  - 三点メニューの登録箇所を `PlayerActionMenu.bind(...)` に差し替え、`@id/video_action_bar` を `PlayerActionRow` に置き換える。
- `ym_morphe/extensions/ym/src/main/java/app/morphe/extension/ym/ArtworkGradientView.java`
  - `player_thumbnail` の BitmapDrawable や代表的な drawable ラッパーから画像を取得し、32×32 に縮小してぼかし、テーマ色と混合。主画像が取得できないときはミニプレイヤーの pager 内で最も大きく見える画像も試す。0% はテーマ色、100% はぼかした画像。
  - 表示中は 500ms ごとに再確認し、ウィンドウ・View の表示復帰時にも即座に再試行。短い読み込み失敗では前の小さなぼかしを最大 5 秒保持。小さなぼかしをメモリ上に最大 60 秒キャッシュし、画面再作成時に一時表示できるようにする。
  - 次の画像が取得できたら 300ms でクロスフェード。元の大きな Bitmap は弱参照のみ保持。取得不能が続いた場合はテーマ色に戻る。
  - 各フレームの可視領域の変化を検出して center-crop を更新し、縮小・展開の途中でも表示領域にぼかしを合わせる。背景 View はタッチ・フォーカス・アクセシビリティの対象にしない。
  - View の拡大率・移動量を直接変更しない。ハードウェア Bitmap は 400 万画素以下なら一時コピー、超える場合はフォールバック。
- `ym_morphe/extensions/ym/src/main/java/app/morphe/extension/ym/GradientSettingsActivity.java`
  - YouTube Music の設定に「ym_morphe プレイヤー設定」を追加。背景のジャケット画像の割合を 0〜100% で調整。
  - 音声キャッシュの優先保持スイッチ、キャッシュ上限（プリセット6種＋数値入力）、保持基準の3項目、保存ボタンを追加。5項目は `CacheRetentionPreferences.saveAll(...)` で一括保存し、`NativeCacheRetention.applyPreferences(...)` で即時反映する。
  - 「推測データ削減量プレビュー」カードを追加。`CacheSavingsEstimator` による月間削減量・収容曲数・保護枠・警告を入力のたびに更新し、`CacheSavingsChartView` が上限別の比較を描画する。実測キャッシュ・再生履歴・空き容量は `ym-cache-ui-stats` スレッドで読み込んで UI へ反映する（UI スレッドはディスク I/O・ホストロックに触れない）。
  - 「アプリ全体のテーマへのジャケット色反映度」スライダー（`app_theme_color_strength`、0〜100%）を追加し、スクロール背景を `ArtworkTheme.background(...)` で描画する。新旧どちらのエンジンでも同じスライダーを使い、旧エンジンは `ArtworkPalette.surfaceColor(...)` の100%色を標準の暗色へ補間する（0% は塗装しない）。`app_theme_color_strength` が未設定のときの初期値は、旧エンジンでは以前のスイッチ（`artwork_app_theme`）を引き継ぎ、新エンジンでは 100%。
  - Android 14 以降・パッケージ名変更後でも起動できるよう、設定画面への Intent を実行時に明示的なコンポーネントに変換する。SM-S942Q（クローン `ymverify`）で画面表示・プレビュー更新・`16 MB` 切替の即時適用を確認済み。
- `ym_morphe/extensions/ym/src/main/java/app/morphe/extension/ym/CacheSavingsEstimator.java`
  - Android 非依存の純 Java 推測クラス。標準 256 MB・1曲平均 3.8 MB・基準曲 210 秒・最大保護 50 曲を定数化し、LRU ヒット率と優先保持の救済分から月間削減量を求める。`tests/java/.../CacheSavingsEstimatorTest.java` で検証。
- `ym_morphe/extensions/ym/src/main/java/app/morphe/extension/ym/CacheSavingsChartView.java`
  - キャッシュ上限ごとの推測削減量を比較する軽量なカスタム View。Android 標準の API だけで描画し、入力変更時に即時更新する。

## ビルド
```bash
cd ym_morphe
export JAVA_HOME="$PWD/../tools/jdk21" ANDROID_HOME="$PWD/../tools/android-sdk"
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :patches:buildAndroid --no-daemon -Pgpr.user=unused -Pgpr.key=unused
```
`unused` は GitHub Packages の認証を回避するためのダミー値。`morphe-patcher` v2.3.0 と `morphe-patches-library` v2.1.1 は `../` のローカルソースを composite build として使用する。

## 確認済み
- ビルド成功、パッチ一覧は `ym_morphe` と `Move player action buttons into menu` の 2 件。
- バンドルには `extensions/ym.mpe` のみを含み、他アプリ・他パッチの拡張を含まない。
- 対象 APK への適用成功。公式 GmsCore support と同時適用し、CardView の elevation、元のプレイヤー子要素の順序・配置属性、および新規背景の挿入位置を検証。実際の Android での表示確認ではない。
- `tests/check_layout_compat.py`、`tests/check_ym_morphe.py` でリソース・バンドル構成を検査。`tests/java/.../ArtworkBlurTest.java`、`ArtworkCropTest.java`、`ArtworkPaletteTest.java`、`ArtworkThemeColorsTest.java`、`CacheSavingsEstimatorTest.java` で計算を JVM 上で検査。

## 未確認・制約
- 実機/エミュレーター未接続のため、小さく残る症状が解消したか、元々のキュー表示時の重なり、設定画面の起動・設定保存、見た目、曲変更時のグラデーション追従、操作、横画面・小画面は未確認。
- 対応していない Drawable、巨大な hardware Bitmap、画像取得失敗が続く場合は、猶予後にテーマ色になる。復帰中は前のジャケット画像が一時的に残る可能性がある。
- 公式 GmsCore support との同時パッチ適用は検証したが、実機での併用動作とその他の公式パッチとの併用は未確認。パッチバンドルは未署名。
- `morphe-patches/` は参考にした公式ソースで、成果物には含まれない。

## 次の作業
1. 実機で全画面・縮小中・ミニプレイヤーに背景が表示されるか、文字とボタンの可読性、角丸、前後関係、スリープやアプリ切替復帰、曲変更時の更新を確認する。
2. 参考画像との差（上部の再生元表示、お気に入り、下部の接続先・キュー等）を埋める。動的な位置計算の調査が必要。
3. 再生・メニュー・お気に入り・キューの操作と、動画/広告/横画面での影響を確認する。
