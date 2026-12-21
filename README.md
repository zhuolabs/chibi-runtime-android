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

### 依存関係の定期更新

毎日 03:27 UTC（日本時間 12:27）に、公式 chibi-runtime の最新コミットと、そのコミットのモデルカタログを確認します。モデルの Hugging Face リビジョンと SHA-256 は `chibi-runtime-kt/models.json` で管理します。カタログに記載された組み合わせを使うため、ランタイムとモデルを同じ変更として検証できます。

更新がある場合だけ、Cargo.lock を更新し、サンプル APK・Maven ZIP のビルドと実モデルでの合成テストを実行します。成功後に更新コミットとタグを push し、GitHub Release に成果物を添付します。初回は `v0.1.0`、以降は最新の安定版タグのパッチ番号を繰り上げます。Actions の「Update Chibi dependencies」から手動でも実行できます。タグの push 後に公開処理が失敗した場合は、同じ実行の失敗したジョブを再実行できます。
