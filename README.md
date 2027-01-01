# Chibi Runtime for Android

Rust 製の [chibi-runtime](https://github.com/simulacra-inc/chibi-runtime) を使う Android 向けのオフライン日本語音声ライブラリです。TTS と ASR の AAR にモデル、JNI ライブラリ、発音辞書を同梱します。

> **実験的ライブラリ**: 0.x では上流機能を優先し、API は破壊的に変更されることがあります。

## 最新の更新内容

Android **v0.1.3**。対象上流コミット: https://github.com/simulacra-inc/chibi-runtime/commit/68ef4f982ff9c1d24f2bd9304882aa348679d175

### 追加・変更されたAPI

- 上流に追加された ASR-v2 はビーム幅・単語バイアス・フィラー制御とチャンク逐次認識を提供します。既存の ASR-v1 とは別モデル形式・別モデルファイルのエンジンです。現在の固定モデルピンに ASR-v2 の重みがないため、この Android リリースでは公開せず、[音声認識](#音声認識)の既存 API を維持します。
- 上流の MaAI 会話ターン・相づち・うなずき推定も新しい3モデルを必要とするため、Android API には含めません。
- TTS の公開 API に変更はありません。既存の同期タイミング調整 `TimingCallback` は発話ごとに予測フレームを受け取り、その場で変更できます。詳細は[読み上げ速度とタイミング](#読み上げ速度とタイミング)を参照してください。

### 移行方法

- 既存の Android TTS / ASR-v1 API に移行作業はありません。ASR-v2 と MaAI は追加の別 API としてもまだ提供していないため、今回の更新で呼び出しコードを変更する必要はありません。

### 未対応・制約

- ASR-v2 の int8 / int4 モデルと MaAI のモデルは現在の固定 Android モデルピンに含まれず、形式・配布元・ライセンスを確認していない重みは追加していません。対応はモデルの検証済みピンが用意されてから行います。
- TTS タイミングコールバックは合成スレッドで同期的に実行されます。同一インスタンスをコールバック内から再操作しないでください。推論中のキャンセルは公開 API では扱えないため、モデルのロードと推論はワーカースレッドで実行してください。
- Android instrumentation test は APK に組み立てますが、実機またはエミュレータでは実行していません。

## ライブラリの導入

対応端末は API 24以上の `arm64-v8a` または `x86_64`です。

```kotlin
dependencies {
    implementation("io.github.zhuolabs:chibi-tts-android:0.1.3")
    implementation("io.github.zhuolabs:chibi-asr-android:0.1.3")
}
```

[GitHub Release](https://github.com/zhuolabs/chibi-runtime-android/releases/tag/v0.1.3) の Maven ZIP を展開し、展開先をリポジトリに追加します。例:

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
  :chibi-asr-android:publishToMavenLocal -PchibiVersion=0.1.3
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
