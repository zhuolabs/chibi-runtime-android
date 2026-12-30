# Chibi Runtime for Android

Rust 製の [chibi-runtime](https://github.com/simulacra-inc/chibi-runtime) を使う Android 向けのオフライン日本語音声ライブラリです。TTS と ASR の AAR にモデル、JNI ライブラリ、発音辞書を同梱します。

> **実験的ライブラリ**: 0.x では上流機能を優先し、API は破壊的に変更されることがあります。

## 最新の更新内容

Android **次期リリース（main、未リリース）**。対象上流コミット: https://github.com/simulacra-inc/chibi-runtime/commit/5108208f8384fe90f5bcc4cec58a6d9a9b08fb5d

### 追加・変更されたAPI

- TTS のタイミング調整を同期コールバック `TimingCallback` に変更しました。発話ごとの予測フレームを受け取り、その場で変更できるため、事前の音声合成は不要です。
- `speed`（既定 `1.0`、範囲 `0.25`〜`4.0`）、`frameMs`、読み・アクセント指定は維持しています。
- ASR の API に変更はありません。

### 移行方法

- v0.1.1 の `timings()` と `synthesize(..., timings = ...)` は廃止しました。代わりに `synthesize(text, timing = ...)` または末尾ラムダを使用してください。詳細は「[読み上げ速度とタイミング](#読み上げ速度とタイミング)」を参照してください。
- タイミングを指定しない通常の合成は従来どおりです。

### 未対応・制約

- コールバックは合成スレッドで同期的に実行されます。同一インスタンスをコールバック内から再操作しないでください。
- Android instrumentation test は実機またはエミュレータでの確認が必要です。
- 推論中のキャンセルは公開 API では扱えません。モデルのロードと推論はワーカースレッドで実行してください。

## ライブラリの導入

> 以下の API 例は main の開発版を対象としています。公開済みの v0.1.1 は [旧 README](https://github.com/zhuolabs/chibi-runtime-android/blob/v0.1.1/README.md) を参照してください。新 API を試す場合は main をビルドしてローカル Maven に公開してください。

対応端末は API 24以上の `arm64-v8a` または `x86_64`です。

```kotlin
dependencies {
    implementation("io.github.zhuolabs:chibi-tts-android:0.1.2-SNAPSHOT")
    implementation("io.github.zhuolabs:chibi-asr-android:0.1.2-SNAPSHOT")
}
```

リリース済みバージョンは GitHub Release の Maven ZIP を展開し、展開先をリポジトリに追加します。例:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("chibi-maven") }
    }
}
```

main の開発版（上記 SNAPSHOT）をローカルで公開する場合:

```sh
./gradlew :chibi-tts-android:publishToMavenLocal \
  :chibi-asr-android:publishToMavenLocal -PchibiVersion=0.1.2-SNAPSHOT
```

この場合は `mavenLocal()` をリポジトリに追加します。

## 音声合成

モデルのロードと推論はワーカースレッドで行います。インスタンスはスレッドセーフですが、各モデル推論を同時に実行する必要がなければ再利用してください。

```kotlin
import io.github.zhuolabs.chibi.tts.ChibiTts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val audio = withContext(Dispatchers.IO) {
    ChibiTts.load().use { tts ->
        tts.synthesize("今日はいい天気ですね。")
    }
}
// audio.pcm16: モノラル・符号付き16ビット・リトルエンディアンPCM
// audio.sampleRate: Hz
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
    "深津さんは東雲の市場にいます。",
    words = listOf(
        ChibiTts.Pronunciation("市場", "イチバ"),
    ),
)
```

読みはカタカナです。長音は `ー`、`'` は直前モーラの後の下降位置です。無効な読みや未知の声は `IllegalArgumentException`、モデルロードや破損リソースはロード時に `IllegalStateException` またはリソース不足エラーです。

### 読み上げ速度とタイミング

`speed` は文章全体の速度です。範囲外、`NaN`、無限値は `IllegalArgumentException` です。

フレーム単位の制御では、音声合成の途中でモデルの予測値を受け取り、変更後のフレーム数を返します。予測だけのために別の推論を実行する必要はありません。

```kotlin
val audio = tts.synthesize("あはは、それはいいですね。") { timing ->
    timing.frames.mapIndexed { i, frames ->
        if (timing.symbols[i] == "h") frames + 2 else frames
    }
}
```

`Timing` の内容:

| プロパティ | 内容 |
| --- | --- |
| `sentence: String` | 正規化・分割済みの発話テキスト |
| `symbols: List<String>` | モデルに渡した音素シンボル（境界記号を含む） |
| `frames: List<Long>` | 各シンボルの予測フレーム数（`speed` 適用済み） |

1フレームは `tts.frameMs` ミリ秒です。変更量をミリ秒から計算する場合は、合成の前に `frameMs` を取得してください。

```kotlin
import kotlin.math.roundToLong

val extraFrames = (100.0 / tts.frameMs).roundToLong()
val audio = tts.synthesize("ああ。ああ。", speed = 1.25f) { timing ->
    timing.frames.mapIndexed { i, frames ->
        if (timing.symbols[i] == "a") frames + extraFrames else frames
    }
}
```

- コールバックは実際に合成される発話単位で呼ばれます。長い文章が分割されたり同じ文が繰り返されたりしても、それぞれ独立に調整できます。
- 戻り値は同じ要素数の `List<Long>` です。変更しない場合は `timing.frames` をそのまま返します。
- 個々のフレーム数は0以上、合計は1以上かつモデル上限以内です。長さの不一致、負数、桁あふれ、上限超過は `IllegalArgumentException` になります。
- コールバックで発生した例外は合成を中断し、呼び出し元へ伝播します。同一インスタンスの再操作・closeは禁止です。他のスレッドから同一インスタンスを操作する処理の完了待ちも避けてください。

Java からもラムダで利用できます。

```java
ChibiTts.Audio audio = tts.synthesize(
    "あはは。",
    null,
    1.0f,
    java.util.Collections.emptyList(),
    timing -> {
        java.util.List<Long> frames = new java.util.ArrayList<>(timing.getFrames());
        for (int i = 0; i < frames.size(); i++) {
            if ("h".equals(timing.getSymbols().get(i))) {
                frames.set(i, frames.get(i) + 2L);
            }
        }
        return frames;
    }
);
```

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

- `ChibiTts.load()`、`synthesize()`、`ChibiAsr.load()`、`recognize()` はワーカースレッドで実行します。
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
