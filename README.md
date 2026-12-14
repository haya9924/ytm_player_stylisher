# ytm_player_stylisher / ym_morphe

YouTube Music **9.30.53** 向けの Morphe パッチバンドルです。`ym_morphe`（プレイヤーデザイン）と [Move player action buttons into menu](ym_morphe/README.md#アクションバーを三点メニューに移す) を別々に選べます。

### `ym_morphe`（プレイヤーデザイン）

- ジャケットの角丸、曲情報・シークバーの余白、メニューアイコンを調整
- 全画面・縮小中・ミニプレイヤーにジャケット由来のぼかし背景を追加
- アプリ内設定でプレイヤー背景を調整（0%：テーマ色、100%：ぼかしたジャケット）。白いジャケットでも文字が読めるよう背景の明るさを補正
- [ジャケットの色をアプリ全体に反映](ym_morphe/README.md#ジャケットの色をアプリ全体に反映)：設定の「アプリ全体のテーマへのジャケット色反映度」スライダー（0〜100%、0% で無効、再起動不要）。背景・バー・メニューはプレイヤーと異なるトーンに調整
- [アプリ全体をジャケットデザインにする（新エンジン・実験的）](ym_morphe/README.md#アプリ全体をジャケットデザインにする新エンジン実験的)：Morphe のパッチオプション（初期オフ）。ジャケットから4段階のパレットを作り、画面全体・ナビバー・ツールバーへ反映します。どちらのエンジンでも同じ反映度スライダーで 0〜100% に調整できます
- 「前回の再生を少ない通信で再開する（実験的）」：条件を満たす一時停止でのローカル復元後に、追加のキュー取得だけを省きます（パッチ設定、初期オフ）。
- 音声キャッシュの優先保持と上限設定、データ削減量プレビュー（初期オン・パッチ設定不要）
- [保存済みキャッシュのダウンロードアイコン](ym_morphe/README.md#保存済みキャッシュのダウンロードアイコン実験的)：優先保持で実際にキャッシュに残っている曲だけ、三点ボタンの左に白いダウンロードアイコンを表示（パッチ設定、初期オン）
- 画面復帰時の再取得と曲変更時のクロスフェード
- [再生優先（実験的・初期オフ）](ym_morphe/NETWORK_PRIORITY.md)：再生準備・バッファ不足時に別曲の新規先読みを控える

### `Move player action buttons into menu`

全画面プレイヤーの操作ボタンを普段はたたみ、右上の三点ボタン → **「曲の操作」** で使えるようにします。初期状態では未選択です。純正メニューも **「標準メニュー」** から開けます。

**実験的な実装です。ビルドと APK への適用は検証していますが、実機の表示・操作・端末ごとの互換性は未検証です。**

## パッチをダウンロード（GitHub Actions）

1. [Actions → Patch artifact](https://github.com/haya9924/ytm_player_stylisher/actions/workflows/patch-artifact.yml) で `main` の最新の成功した実行を開きます。
2. 実行結果の **Artifacts** から `ym_morphe-<バージョン>-<コミット>` をダウンロードします（GitHub へのログインが必要）。
3. ZIP を展開し、中の `patches-<バージョン>.mpp` を Morphe のパッチバンドルとして使います。

`main` への push または手動実行でビルドし、Artifact は **30日間**保持します。配布するのは未署名の `.mpp` だけです。YouTube Music の APK は含まず、CI では APK への適用や実機再生は検証しません。

## ソースとビルド

ソースは [`ym_morphe/`](ym_morphe/)、実装の詳細と制約は [README](ym_morphe/README.md) を参照してください。

JDK 21 と Android SDK（API 36 / 対応する Build Tools）が必要です。Gradle の Java toolchain は JDK 17 を使用します。

```sh
cd ym_morphe
# JAVA_HOME / ANDROID_HOME は自分の環境のパスを設定する
./gradlew :patches:buildAndroid --no-daemon
```

出力は `ym_morphe/patches/build/libs/patches-1.8.0.mpp` です。APK 自体は同梱していません。対応する正規の APK を別途用意してください。

### 依存関係

GitHub Packages を利用する場合、必要な認証情報は環境変数 `GITHUB_ACTOR` / `GITHUB_TOKEN`、または **リポジトリ外の** `~/.gradle/gradle.properties` に設定してください。トークンをプロジェクトのファイルやコマンド例に書き込まないでください。

この開発環境では、リポジトリ直下に次の依存ソースを別途配置し、`settings.gradle.kts` の optional composite build を使用しています。依存ソースそのものは公開対象に含めません。

公式パッチ 2.5.0（`Patcher-Version: 2.8.2`）と同じツールチェーンでビルドするため、依存は次の版に合わせています。

| 配置先 | リポジトリ | 検証した commit |
| --- | --- | --- |
| `morphe-patcher/` | https://github.com/MorpheApp/morphe-patcher | `b3ec1e5994373d952c22a72942fab29b100cf672`（v2.8.2） |
| `morphe-patches-library/` | https://github.com/MorpheApp/morphe-patches-library | `ba3df5b9ed93b3bf486e6e18df7667d9f879a2c2`（v2.3.3） |
| `morphe-patches-gradle-plugin/` | https://github.com/MorpheApp/morphe-patches-gradle-plugin | `b5371bf51650a76c968d412f027bb38ffc679529`（v2.3.0、settings plugin `software.morphe.patches`） |

依存ソースとその Gradle プラグインがローカルで解決できる構成では、認証用プロパティに実際の秘密を渡さず、次のダミー値でビルドを検証しました。

```sh
./gradlew :patches:buildAndroid --no-daemon -Pgpr.user=unused -Pgpr.key=unused
```

## テスト

ぼかし・縮小領域・配色とコントラストの計算は Android 端末なしで検査できます。

```sh
mkdir -p /tmp/ym-player-tests
javac -d /tmp/ym-player-tests \
  ym_morphe/extensions/ym/src/main/java/app/morphe/extension/ym/Artwork{Blur,Crop,Palette}.java \
  tests/java/app/morphe/extension/ym/Artwork{Blur,Crop,Palette}Test.java
java -cp /tmp/ym-player-tests app.morphe.extension.ym.ArtworkBlurTest
java -cp /tmp/ym-player-tests app.morphe.extension.ym.ArtworkCropTest
java -cp /tmp/ym-player-tests app.morphe.extension.ym.ArtworkPaletteTest
```

- `tests/check_ym_morphe.py`：ビルドしたバンドルとパッチ適用済み APK を検査
- `tests/check_artwork_theme.py AAPT2 PATCHED_APK SMALI_DIRECTORY`：適用後 APK と `apktool d -r` の出力から配色リソース・DEX フックを検査
- `bash tests/emulator/artwork/build.sh output/artwork-theme`：同じ配色クラスを使う Android 検証用 APK をビルド。起動すると切り替え・標準色への復帰・白ジャケットの検査を自動実行
- `tests/check_cache_indicator.py PATCHED_APK on|off`：適用後 DEX で、アイコン attach が `WatchWhileLayout.onFinishInflate` の最後に 1 回だけ入ることを検査（`off` では未挿入）。あわせて、点滅機構（`ValueAnimator`）が残っていないこと、廃止した `OverflowCacheBadge` が同梱されていないことを確認
- `bash tests/emulator/cache-icon/build.sh output/cache-icon`：本番の `CacheSavedIndicator` をリフレクションで生成し、`glyphBounds` が返す位置に本番 Drawable を描く Android 検証用 APK をビルド。9.30.53 の上部ボタン列を再現した行で、24dp のアイコン枠・三点アイコン枠の左への配置・キャストやピルとの非重複を起動時に assert し、描けない行（隣が小さい・画面外）も確認する。`wm density` を切り替えて端数密度（450 dpi など）でも確認できる
- `tests/check_player_action_overflow.py ORIGINAL OVERFLOW STYLING BOTH`：元 APK と3通りの適用後 APK を比較し、操作行と三点ボタンの変更が移動パッチを選択したときだけ入ることを検査
- `tests/check_layout_compat.py ORIGINAL_DECODED PATCHED_DECODED`：apktool で展開した元 APK と適用後 APK の背景位置・描画順のリソースを比較
- `tests/java/.../CacheSavingsEstimatorTest.java`：キャッシュ上限・優先保持の削減量推測を JVM 上で検査
- `tests/native_cache_retention/NativeCacheRetentionTest.java`：ネイティブキャッシュ保持の判定を検査

これらは実機での見た目やタッチ操作を保証するテストではありません。

## 公開対象・秘密情報

`.gitignore` は `/home/ai/pi-pocket/box_markdown` の Gradle / Android 用方針を参考に、より厳しくしています。

APK、解析したアプリのコード、クラッシュログ、SDK・ツール、依存チェックアウト、ビルド成果物、キャッシュ、署名鍵、環境ファイル、認証情報はコミットしません。Gradle Wrapper JAR だけは再現性のため追跡します。`.gitignore` だけに頼らず、公開前に差分と秘密情報のスキャンを確認してください。

## ライセンス

初期リポジトリの [MIT LICENSE](LICENSE) は維持しています。Morphe ベースのパッチプロジェクトには [`ym_morphe/LICENSE`](ym_morphe/LICENSE)（GPLv3）と [`ym_morphe/NOTICE`](ym_morphe/NOTICE) が適用されます。Gradle Wrapper などの第三者コンポーネントには各提供元のライセンスが適用されます。

## パッチバンドル（GitHub Actions の artifact）

`Patch artifact` ワークフロー（`.github/workflows/patch-artifact.yml`）は push 時と手動実行時に次を artifact として公開します。

- `ym_morphe-<version>-<sha>`: このプロジェクトのバンドル（`patches-<version>.mpp`）
- `ym_morphe-<version>-<sha>-with-official`: 上記と公式 Morphe Patches（`vars.OFFICIAL_BUNDLE_TAG`、既定 `v2.5.0`）の `.mpp` を同梱した ZIP

Morphe は複数のバンドルを同時に読み込めるため、`-with-official` の ZIP を展開し、**2 つの `.mpp` をどちらも Morphe に追加**してから、公式は推奨セット、`ym_morphe` は必要なものを選んで適用します。

単一ファイルへの統合は行いません。`scripts/merge_patch_bundles.py` で作った統合バンドルは古い CLI では読めますが、公式 2.5.0 と統合したものを新しい Morphe CLI（2.7.0）で列挙すると `ym_morphe` 側の 2 件しか表示されず、公式パッチが適用対象から外れます。`ym_morphe` を公式 2.5.0 と併用するには、このリポジトリの依存も公式と同じ **patches-library 2.3.3 / patcher 2.8.2 / settings plugin `software.morphe.patches` 2.3.0** でビルドする必要があります（旧 2.1.1 でビルドしたバンドルは `NoSuchMethodError` で失敗します）。

ワークフローは公式リリース資産をタグ固定で取得します（`vars.OFFICIAL_BUNDLE_TAG` で変更可、`vars.OFFICIAL_BUNDLE_SHA256` を設定すると digest も検証）。統合バンドルをどうしてもローカルで作りたい場合:

```bash
python3 scripts/merge_patch_bundles.py \
  --base /path/to/official/patches-2.5.0.mpp \
  --extra ym_morphe/patches/build/libs/patches-1.8.0.mpp \
  --output output/ym_morphe-with-official.mpp \
  --d8 tools/android-sdk/build-tools/36.0.0/d8
```
