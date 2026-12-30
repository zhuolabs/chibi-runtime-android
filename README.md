# Chibi Runtime for Android

Rust 製の [chibi-runtime](https://github.com/simulacra-inc/chibi-runtime) を使う Android 向けのオフライン日本語音声ライブラリです。TTS と ASR の AAR にモデル、JNI ライブラリ、発音辞書を同梱します。

> **実験的ライブラリ**: 0.x では上流機能を優先し、API は破壊的に変更されることがあります。

## 最新の更新内容

Android **v0.1.1**。対象上流コミット: https://github.com/simulacra-inc/chibi-runtime/commit/5108208f8384fe90f5bcc4cec58a6d9a9b08fb5d

### 追加・変更されたAPI

- TTS に `speed`（既定 `1.0`、範囲 `0.25`〜`4.0`）とフレーム単位のタイミング制御を追加しました。詳細は「[読み上げ速度とタイミング](#読み上げ速度とタイミング)」を参照してください。
- `frameMs` は 1フレームの長さ（ミリ秒）です。`timings()` は分割された各発話のシンボルと予測フレームを返します。
- TTS の合成 API は `voice`、`speed`、読み上げ単語、タイミングオーバーライドを1つの Kotlin メソッドにまとめました。
- ASR は入力長、PCM16形式、ライフサイクルの扱いを維持し、閉じたインスタンスでは `IllegalStateException` を返します。

### 移行方法

- TTS の旧オーバーロードも名前付き引数で互換性を保つ使い方ができます。既定速度は `1.0`、既定声は `null`（同梱モデルの先頭）です。
- 速度やタイミングを使う場合は `tts.synthesize(..., voice = ..., speed = ..., timings = ...)` を使います。
- ASR はメソッド名・戻り値・入力形式の変更はありません。初期化後のインスタンスを再利用し、終了時に `close()` します。

### 未対応・制約

- Upstream の JavaScript callback は Android の BoltFFI `0.33.1` に直接公開していません。代わりに `timings()` で予測値を取得し、変更後の値を `timings` 引数として渡すデータ API を使用します。
- この環境では instrumentation test は実機またはエミュレータで実行されていません。実機でマイク録音・再生・騒音時の認識精度を確認する必要があります。
- モデル推論はサーバー向けではなくオフライン Android 向けです。推論中のキャンセルは公開 API では扱えません。ワーカースレッドで実行し、スレッドプールのキャンセルは合成呼び出し開始前に行ってください。

## ライブラリの導入

対応端末は API 24以上の `arm64-v8a` または `x86_64`です。

```kotlin
dependencies {
    implementation("io.github.zhuolabs:chibi-tts-android:0.1.1")
    implementation("io.github.zhuolabs:chibi-asr-android:0.1.1")
}
```

GitHub Release の Maven ZIP を展開し、展開先をリポジトリに追加します。例:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("chibi-maven") }
    }
}
```

ローカルで公開する場合:

```sh
./gradlew :chibi-tts-android:publishToMavenLocal \
  :chibi-asr-android:publishToMavenLocal -PchibiVersion=0.1.1
```

この場合は `mavenLocal()` をリポジトリに追加します。

## 音声合成

モデルのロードと推論はワーカースレッドで行います。インスタンスはスレッドセーフですが、各モデル推論を同時に実行する必要がなければ再利用してください。

```kotlin
import io.github.zhuolabs.chibi.tts.ChibiTts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val tts = ChibiTts.load()
try {
    val audio = withContext(Dispatchers.IO) {
        tts.synthesize("今日はいい天気ですね。")
    }
    // audio.pcm16: モノラル・符号付き16ビット・リトルエンディアンPCM
    // audio.sampleRate: Hz
} finally {
    tts.close()
}
```

同梱声は `tts.voices` で取得します。先頭が既定です。

```kotlin
val voiceName = tts.voices.firstOrNull()
val audio = tts.synthesize(
    "おはようございます。",
    voice = voiceName,
    speed = 1.25f,
)
```

Java:

```java
ChibiTts tts = ChibiTts.Companion.load();
try {
    ChibiTts.Audio audio = tts.synthesize(
        "今日はいい天気ですね。",
        null,
        1.0f,
        java.util.Collections.emptyList(),
        java.util.Collections.emptyList()
    );
} finally {
    tts.close();
}
```

### 読み・アクセント

インスタンス辞書は以後の合成に反映されます。合成ごとの読みはインスタンス辞書より優先されます。

```kotlin
tts.addWord("深津", "フカ'ツ")
tts.addDictionary("chibi-yomi-words 3\n東雲\tシノ'ノメ\n")

val audio = tts.synthesize(
    "深津さんは東雲にいます。",
    words = listOf(
        ChibiTts.Pronunciation("市場", "イチバ"),
    ),
)
```

読みはカタカナです。長音は `ー`、`'` は直前モーラの後の下降位置です。無効な読みや未知の声は `IllegalArgumentException`、モデルロードや破損リソースはロード時に `IllegalStateException` またはリソース不足エラーです。

### 読み上げ速度とタイミング

`speed` は文章全体の速度です。範囲外、`NaN`、無限値は `IllegalArgumentException` です。

フレーム単位の制御では、まず予測タイミングを取得します。1フレームは `tts.frameMs` ミリ秒です。各 `Timing.frames` は対応する `Timing.symbols` と同じ長さで、変更後の全フレーム数が0またはモデル上限を超える場合は合成が失敗します。

```kotlin
val timings = tts.timings("あはは、それはいいですね。", speed = 1.0f)
val adjusted = timings.map { timing ->
    val frames = timing.frames.toMutableList()
    val laugh = timing.symbols.indexOf("h")
    if (laugh >= 0) {
        for (i in frames.indices) {
            if (timing.symbols[i] == "h") frames[i] = (frames[i] + 2).coerceAtLeast(0)
        }
    }
    timing.copy(frames = frames)
}
val audio = tts.synthesize(
    "あはは、それはいいですね。",
    speed = 1.0f,
    timings = adjusted,
)
```

タイミングは発話ごとに適用されます。シンボル配列を変更せず、フレーム数だけを変更するのが安全です。負数、シンボル数との不一致、桁あふれは拒否されます。

## 音声認識

`recognize()` は最大30秒、16 kHz、モノラル、符号付き16ビット・リトルエンディアンPCMを受け取ります。

```kotlin
import io.github.zhuolabs.chibi.asr.ChibiAsr

val asr = ChibiAsr.load()
try {
    val result = asr.recognize(recordingPcm16)
    println(result.text)
    println(result.kana)
} finally {
    asr.close()
}
```

Java:

```java
ChibiAsr asr = ChibiAsr.Companion.load();
try {
    ChibiAsr.Result result = asr.recognize(pcm16);
    System.out.println(result.getText());
} finally {
    asr.close();
}
```

入力が空、奇数バイト、30秒を超える場合は `IllegalArgumentException` です。使用後は `close()` してください。閉じたインスタンスの再使用は `IllegalStateException`です。

## スレッド・キャンセル・リソース

- `ChibiTts.load()`、`timings()`、`synthesize()`、`ChibiAsr.load()`、`recognize()` はワーカースレッドで実行します。
- ライブラリ内部はネイティブオブジェクトの同期を行いますが、推論呼び出し自体はキャンセルできません。Coroutines のキャンセル後は新しいネイティブ呼び出しを開始しないでください。
- `AutoCloseable` と `use` ブロックでネイティブリソースを確実に解放します。二重 `close()` は安全です。

## サンプルとモジュール

| モジュール | 用途 |
| --- | --- |
| `chibi-tts-binding` | TTS Rust/BoltFFIバインディング |
| `chibi-tts-android` | TTS Android AAR |
| `chibi-asr-binding` | ASR Rust/BoltFFIバインディング |
| `chibi-asr-android` | ASR Android AAR |
| `app` | 合成・ASRのComposeサンプル |

サンプルには声の選択、速度スライダー、合成時間表示、最大30秒の録音機能があります。

## ビルド

JDK 17、Android SDK Platform 36、Build Tools 36.0.0、NDK 28.2.13676358、Rust、`curl`が必要です。

```sh
rustup target add aarch64-linux-android x86_64-linux-android
./gradlew :app:assembleDebug
```

検証:

```sh
cargo check --locked --manifest-path chibi-tts-binding/Cargo.toml
cargo check --locked --manifest-path chibi-asr-binding/Cargo.toml
./gradlew :app:testDebugUnitTest :chibi-tts-android:testDebugUnitTest \
  :chibi-asr-android:testDebugUnitTest :app:assembleDebugAndroidTest
```
