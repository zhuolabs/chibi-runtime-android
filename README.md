# Chibi Runtime for Android

Rust 製の chibi-runtime を使い、端末上で日本語テキストを音声に変換する Android ライブラリと Compose サンプルです。モデルと辞書を AAR に同梱するため、インストール後はオフラインで利用できます。

- `chibi-runtime-binding` は公式リポジトリのリビジョンを固定した Cargo 依存を使う Rust ラッパーです。
- `chibi-runtime-kt` は UniFFI の Kotlin JNI バインディング、ネイティブライブラリ、モデルを含む Maven 用 AAR です。
- `app` では長さの異なる日本語プリセットや自分で入力した文章を再生できます。合成時間はモデル読み込みと再生を除いて計測します。

## ビルド

JDK 17、Android SDK Platform 36、Build Tools 36.0.0、NDK 28.2.13676358、安定版の Rust と `curl` が必要です。対応端末は API 24 以上の arm64-v8a または x86_64 です。

```sh
rustup target add aarch64-linux-android x86_64-linux-android
./gradlew :app:assembleDebug
```

Gradle が Cargo から `uniffi-bindgen-kotlin-jni` と `cargo-ndk` を導入し、Kotlin コードを生成して各 ABI の JNI ライブラリをビルドします。Hugging Face から固定リビジョンの chibi-tts int4、chibi-yomi int4、発音辞書を取得し、SHA-256 を検証して Android アセットに追加します。

## Maven

```sh
./gradlew :chibi-runtime-kt:publishToMavenLocal -PchibiVersion=0.1.0
```

`mavenLocal()` を参照するプロジェクトで `implementation("io.github.zhuolabs:chibi-runtime-kt:0.1.0")` を追加します。モデルの初期化と合成はワーカースレッドで実行し、初期化済みのインスタンスを再利用できます。

```kotlin
import io.github.zhuolabs.chibi.ChibiRuntime

val engine = ChibiRuntime.load(context)
val audio = engine.synthesize("今日はいい天気ですね。")
// audio.pcm16 はモノラルの符号付き 16 ビットのリトルエンディアン PCM
// audio.sampleRate は Hz
```

`publishReleasePublicationToStagingRepository` で `chibi-runtime-kt/build/maven` に Maven リポジトリを出力できます。

## GitHub Actions

main への push と pull request で、インストール可能なデバッグ署名済みサンプル APK と Maven リポジトリの ZIP をビルドします。`v0.1.0` 形式のタグでは同じ成果物を GitHub Release に添付し、タグからライブラリの Maven バージョンを設定します。

## 上流プロジェクト

- [chibi-runtime](https://github.com/simulacra-inc/chibi-runtime)
- [chibi-tts](https://huggingface.co/simulacra-inc/chibi-tts)
- [chibi-yomi](https://huggingface.co/simulacra-inc/chibi-yomi)
- [UniFFI の Gradle 統合](https://mozilla.github.io/uniffi-rs/next/kotlin/gradle.html)
