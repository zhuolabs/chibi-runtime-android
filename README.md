# Chibi Runtime for Android

Rust 製の chibi-runtime を使う Android 向けのオフライン音声ライブラリです。日本語の音声合成・音声認識に対応し、各 AAR にモデルと JNI ライブラリを同梱します。

## ライブラリの使い方

Android アプリの `build.gradle.kts` に、必要なライブラリを追加します。対応端末は API 24 以上の arm64-v8a または x86_64 です。

```kotlin
dependencies {
    implementation("io.github.zhuolabs:chibi-tts-android:0.1.0")
    implementation("io.github.zhuolabs:chibi-asr-android:0.1.0")
}
```

GitHub Release の Maven ZIP を展開し、`settings.gradle.kts` の `dependencyResolutionManagement.repositories` に展開先を追加します。たとえばプロジェクト直下の `chibi-maven/` に展開した場合は、次のように指定します。

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("chibi-maven") }
    }
}
```

ソースからローカルに公開した場合は、代わりに `mavenLocal()` を指定します。

### 音声合成

```kotlin
import io.github.zhuolabs.chibi.tts.ChibiTts

val tts = ChibiTts.load()
val audio = tts.synthesize("今日はいい天気ですね。")
val alternative = tts.synthesize("今日はいい天気ですね。", voice = "mio")
// audio.pcm16 はモノラルの符号付き 16 ビット PCM（リトルエンディアン）
// audio.sampleRate は Hz
```

同梱モデルには `yamato`（既定）と `mio` が入っています。利用できる声の名前は `tts.voices` から取得できます。

上流で予測したモーラ単位の長さを調整する場合は `synthesizeWithTiming` を使えます。既存の `synthesize` のシグネチャと既定音声は変わりません。

```kotlin
ChibiTts.load().use { tts ->
    val audio = tts.synthesizeWithTiming(
        "今日はいい天気ですね。",
        ChibiTts.TimingCallback { predictedFrames -> predictedFrames },
    )
    val samplesPerFrame = tts.frameHopSamples
}
```

コールバックは合成スレッド上でチャンクごとに同期実行されます。入力と同じ要素数の、負でないフレーム数を返してください。合計フレーム数はモデル上限以内で、0 にはできません。コールバック中に同じ `ChibiTts` を呼び出さないでください。`frameHopSamples` は1フレームあたりの出力サンプル数です。

### 読み・アクセントの指定

`ChibiTts` のインスタンスに単語を登録するか、合成ごとに読みを指定できます。

```kotlin
// ワーカースレッドで実行
ChibiTts.load().use { tts ->
    tts.addWord("深津", "フカ'ツ") // インスタンスに登録
    tts.addDictionary("chibi-yomi-words 3\n東雲\tシノ'ノメ\n")
    val audio = tts.synthesize("深津さんは東雲にいます。")
    val alternative = tts.synthesize(
        "市場に行きます。",
        words = listOf(ChibiTts.Pronunciation("市場", "イチバ")),
    )
}
```

読みはカタカナで、長音には `ー` を使います。`'` は直前のモーラの後で音が下がる位置を表します。`フカ'ツ` はカの後で下降、`'サクラ` は平板型です。指定しない場合はモデルがアクセントを推定します。辞書の1行目は `chibi-yomi-words 3`、以降は単語・タブ・読みです。合成時の `words` はインスタンスの辞書に優先され、その合成にだけ適用されます。登録内容はインスタンス内だけに保持され、`close()` 後は引き継がれません。

### 音声認識

```kotlin
import io.github.zhuolabs.chibi.asr.ChibiAsr

val asr = ChibiAsr.load()
// recordingPcm16 は 16 kHz モノラルの PCM16（リトルエンディアン、最大30秒）
val result = asr.recognize(recordingPcm16)
println(result.text)
println(result.kana)
```

`load()` は同梱モデルを Java リソースから読み込みます。モデルの初期化と推論はワーカースレッドで実行し、初期化したインスタンスは再利用でき、使用後は `close()` で解放します。

上流更新の API 差分、互換性、移行例、検証結果は [docs/chibi-upstream-update.md](docs/chibi-upstream-update.md) を参照してください。

## モジュールとサンプル

| モジュール | 用途 |
| --- | --- |
| `chibi-tts-binding` | Android 用の Rust JNI バインディング |
| `chibi-tts-android` | Android 用の音声合成 AAR |
| `chibi-asr-binding` | Android 用の Rust JNI バインディング |
| `chibi-asr-android` | Android 用の音声認識 AAR |
| `app` | 音声合成と音声認識を切り替えて試せる Compose サンプル |

サンプルの音声合成タブでは、日本語プリセットと自由入力を再生できます。音声認識タブでは、マイクを許可して最大30秒録音できます。どちらのタブも、モデルの読み込みを除いた処理時間を表示します。

## Android のビルド

JDK 17、Android SDK Platform 36、Build Tools 36.0.0、NDK 28.2.13676358、安定版の Rust と `curl` が必要です。

```sh
rustup target add aarch64-linux-android x86_64-linux-android
./gradlew :app:assembleDebug
```

TTS と ASR の Android モジュールは、`build-logic` の Gradle convention plugin を組み合わせています。

- `boltffi-android` は `boltFfiAndroid.crateDirectory` で指定したクレートの `Cargo.toml` から BoltFFI CLI のバージョンを取得し、同じバージョンの CLI をモジュール間で共有します。Android の最小 API レベル、ABI、名前空間から Kotlin と JNI ライブラリの生成設定を作ります。
- `chibi-model-resources` は `models.json` に固定した Hugging Face リビジョンからモデルを取得し、SHA-256 を照合します。TTS は chibi-tts・chibi-yomi の int4 モデルと発音辞書、ASR は chibi-asr の int8 モデルを使用します。
- `android-maven-publish` は、各モジュールの `androidMaven` に指定された POM 情報を使い、release AAR とソース JAR を公開します。

両 AAR をローカル Maven リポジトリに公開する場合は、次のコマンドを使います。

```sh
./gradlew :chibi-tts-android:publishToMavenLocal :chibi-asr-android:publishToMavenLocal -PchibiVersion=0.1.0
```

## GitHub Actions

main への push と pull request でデバッグ署名済みのサンプル APK と、Android 用 AAR 2種を収録した Maven ZIP を作成します。`v0.1.0` 形式のタグでは、同じ成果物を GitHub Release に添付します。

毎日 03:27 UTC（日本時間 12:27）に公式 chibi-runtime の HEAD と同じコミットのモデルカタログを確認します。差分がある場合、固定リビジョン・モデルを更新し、Copilot CLI が上流 API の差分を調べて Rust/BoltFFI・Kotlin ラッパーやテストを修正します。別のクリーンな runner で APK・Maven ZIP のビルドとAndroid JVM テスト・instrumentation test APK のビルド・通常の Rust テスト・実モデルテストを実行し、成功した候補のみ PR を作成します。未マージの自動更新 PR があれば次の実行をスキップします。「Update Chibi dependencies」から main を選んで手動実行できます。

### 自動追従の設定

- 個人リポジトリ所有者に有効な GitHub Copilot 利用資格・利用枠が必要です。Copilot CLI は `GITHUB_TOKEN` と `copilot-requests: write` を使用するため、追加の Secret は不要です。利用料金は所有者の Copilot に計上されます。
- Settings → Actions → General → Workflow permissions で **Allow GitHub Actions to create and approve pull requests** を有効にしてください。PR 作成ジョブだけに `contents: write` / `pull-requests: write` を付与します。Copilot ジョブは書き込み権限を持たず、main の定期・手動実行からだけ動作します。
- 自動作成された PR の通常 CI は GitHub の仕様により承認待ちになることがあります。必要なら PR の Approve workflows to run を押してください。更新 workflow 自体は PR 作成前に独立して検証します。
- AI は API 差分の分析・修正に利用しますが完全性を保証しません。PR で互換性、追加 API、テスト、モデル、リソース寿命を確認してください。Android 実機・エミュレータのテストは別途実施してください。
- main への直接 push、自動マージ、タグ作成、リリース公開は自動更新から行いません。レビュー後にマージし、公開したいときは従来どおり `vX.Y.Z` タグを手動で push してください。PR に次の候補バージョンを記載します。
- Copilot CLI の利用枠を超えた場合や検証が失敗した場合は Actions のログを確認し、原因を解消して再実行してください。

参考: [Copilot CLI in Actions](https://docs.github.com/en/copilot/how-tos/copilot-cli/use-copilot-cli-in-actions)、[CLI programmatic execution](https://docs.github.com/en/copilot/how-tos/copilot-cli/automate-copilot-cli/run-cli-programmatically)。

## 上流プロジェクト

- [chibi-runtime](https://github.com/simulacra-inc/chibi-runtime)
- [chibi-asr の紹介](https://nyosegawa.com/posts/chibi-asr/)
- [chibi-tts](https://huggingface.co/simulacra-inc/chibi-tts)
- [chibi-yomi](https://huggingface.co/simulacra-inc/chibi-yomi)
- [chibi-asr](https://huggingface.co/simulacra-inc/chibi-asr)
- [BoltFFI](https://github.com/boltffi/boltffi)
