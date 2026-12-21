# Chibi Runtime for Kotlin

Rust 製の chibi-runtime を使うオフライン音声ライブラリです。日本語の音声合成と音声認識は Android とデスクトップ JVM に対応します。AAR と JAR は、それぞれの用途に必要なモデルと JNI ライブラリを同梱します。

| モジュール | 用途 |
| --- | --- |
| `chibi-tts-binding` | Android・JVM 共通の Rust JNI バインディング |
| `chibi-tts-android` | Android 用の音声合成 AAR |
| `chibi-tts-jvm` | デスクトップ JVM 用の音声合成 JAR |
| `chibi-asr-binding` | Android・JVM 共通の Rust JNI バインディング |
| `chibi-asr-android` | Android 用の音声認識 AAR |
| `chibi-asr-jvm` | 16 kHz モノラル音声から表示テキストとカタカナの読みを認識する JVM JAR |
| `app` | 音声合成と音声認識を切り替えて試せる Compose サンプル |

サンプルの音声合成タブでは、日本語プリセットと自由入力を再生できます。音声認識タブでは、マイクを許可して最大30秒録音できます。どちらのタブも、モデルの読み込みを除いた処理時間を表示します。

## Android のビルド

JDK 17、Android SDK Platform 36、Build Tools 36.0.0、NDK 28.2.13676358、安定版の Rust と `curl` が必要です。対応端末は API 24 以上の arm64-v8a または x86_64 です。

```sh
rustup target add aarch64-linux-android x86_64-linux-android
./gradlew :app:assembleDebug
```

Gradle が Cargo から UniFFI の Kotlin JNI ジェネレーターと cargo-ndk を導入し、対応 ABI の JNI ライブラリをビルドします。各ライブラリの `models.json` に固定した Hugging Face リビジョンからアセットを取得し、SHA-256 を照合します。TTS は chibi-tts・chibi-yomi の int4 モデルと発音辞書、ASR は chibi-asr の int8 モデルを使用します。

## デスクトップ JVM のビルド

JDK 17、安定版の Rust、`curl` が必要です。ローカルの `jar` と `publishToMavenLocal` は、ビルドしたホスト用 JNI とモデルを JAR に同梱します。

```sh
./gradlew :chibi-tts-jvm:smokeTest :chibi-asr-jvm:smokeTest \
  :chibi-tts-jvm:publishToMavenLocal :chibi-asr-jvm:publishToMavenLocal -PchibiVersion=0.1.0
```

GitHub Actions の Maven ZIP に入る JVM JAR は Linux（glibc）、macOS の x86_64・ARM64 と Windows の x86_64 をまとめて収録します。実行時にモデルを JAR から読み込み、実行環境に対応する JNI ライブラリを一時ディレクトリに展開します。

## Maven

```sh
./gradlew :chibi-tts-android:publishToMavenLocal :chibi-asr-android:publishToMavenLocal -PchibiVersion=0.1.0
```

`mavenLocal()` を参照するプロジェクトで、必要なライブラリを追加します。

```kotlin
implementation("io.github.zhuolabs:chibi-tts-android:0.1.0")
implementation("io.github.zhuolabs:chibi-asr-android:0.1.0")
```

デスクトップでは必要なライブラリを追加します。

```kotlin
implementation("io.github.zhuolabs:chibi-tts-jvm:0.1.0")
implementation("io.github.zhuolabs:chibi-asr-jvm:0.1.0")
```

```kotlin
import io.github.zhuolabs.chibi.tts.ChibiTts
import io.github.zhuolabs.chibi.asr.ChibiAsr

val tts = ChibiTts.load()
val audio = tts.synthesize("今日はいい天気ですね。")

val asr = ChibiAsr.load()
val result = asr.recognize(recordingPcm16) // 16 kHz モノラル PCM16
println(result.text)
println(result.kana)
```

モデルの初期化と推論はワーカースレッドで実行します。初期化したインスタンスは再利用できます。

```kotlin
import io.github.zhuolabs.chibi.tts.ChibiTts
import io.github.zhuolabs.chibi.asr.ChibiAsr

val audio = ChibiTts.load(context).synthesize("今日はいい天気ですね。")
// audio.pcm16 は符号付き 16 ビットのリトルエンディアン PCM
// audio.sampleRate は Hz

val result = ChibiAsr.load(context).recognize(recordingPcm16)
// recordingPcm16 は 16 kHz モノラルの PCM16（リトルエンディアン、最大30秒）
println(result.text)
println(result.kana)
```

## GitHub Actions

main への push と pull request でデバッグ署名済みのサンプル APK と、Android 用 AAR 2種と JVM 用 JAR 2種 を収録した Maven ZIP を作成します。`v0.1.0` 形式のタグでは、同じ成果物を GitHub Release に添付します。

毎日 03:27 UTC（日本時間 12:27）に公式 chibi-runtime の最新コミットとモデルカタログを確認します。差分がある場合は TTS・ASR の固定リビジョンを更新し、ビルドと実モデルを使ったテストが成功してからタグを push して GitHub Release を公開します。初回は `v0.1.0`、以降は最新安定版のパッチ番号を繰り上げます。「Update Chibi dependencies」から手動実行もできます。タグの push 後に公開処理が失敗した場合は、同じ実行の失敗したジョブを再実行できます。

## 上流プロジェクト

- [chibi-runtime](https://github.com/simulacra-inc/chibi-runtime)
- [chibi-asr の紹介](https://nyosegawa.com/posts/chibi-asr/)
- [chibi-tts](https://huggingface.co/simulacra-inc/chibi-tts)
- [chibi-yomi](https://huggingface.co/simulacra-inc/chibi-yomi)
- [chibi-asr](https://huggingface.co/simulacra-inc/chibi-asr)
- [UniFFI の Gradle 統合](https://mozilla.github.io/uniffi-rs/next/kotlin/gradle.html)
