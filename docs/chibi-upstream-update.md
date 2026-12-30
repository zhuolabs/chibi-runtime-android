# Chibi Runtime upstream API update

The Android bindings now target upstream revision
`5108208f8384fe90f5bcc4cec58a6d9a9b08fb5d` (previously
`238638e7cd3e41da7103c5b9353b23d0d6eef1b4`). The trusted updater's Cargo
revision and model pins were retained.

## TTS timing API

Upstream's `chibi_tts::model::Model::synthesize` now takes a one-shot timing
function. It receives the predicted frame count for each token, including edge
tokens, and returns the frame counts used for synthesis. The Android Rust
binding keeps `Speaker::synthesize` and `Speaker::synthesize_with_words`
unchanged and supplies the predicted counts unchanged by default. A new
`Speaker::synthesize_with_timing` exposes the adjustment.

Kotlin callers can use `ChibiTts.synthesizeWithTiming`; Java callers can use
the same overload with the `ChibiTts.DurationCallback` SAM:

```kotlin
val audio = tts.synthesizeWithTiming("こんにちは。") { predicted ->
    predicted.map { it * 2L }
}
```

```java
ChibiTts.Audio audio = tts.synthesizeWithTiming("こんにちは。", frames -> frames);
```

The callback runs synchronously on the calling thread, once for each segment
that is synthesized. It must return one non-negative frame count per input
token. Individual tokens may have zero frames, but the total must be between
one and the model's `max_frames`; invalid results become
`IllegalArgumentException` in Kotlin/Java. Existing APIs retain their defaults
and output timing. Callback-driven synthesis re-entry is rejected, and closing
the wrapper during its callback is rejected. Pronunciation dictionaries are
snapshotted before inference, so a callback may update them without blocking;
such updates affect later calls.

## ASR API decisions

The target Rust API includes stateful `listen`/`listen_end` partial recognition
and lower-level streaming/diagnostic methods. These are not added to the Android
API in this update: the wrapper and sample expose bounded, one-shot PCM
recognition, while a streaming facade needs explicit session reset, timestamp,
cancellation, and finalization semantics. The detailed encoder/decoder and
stream-stage outputs are implementation/diagnostic surfaces rather than
stable Android results. `ChibiAsr.recognize` and its 30-second input limit
remain unchanged.

No web-only API or model internals are exposed. Existing Kotlin and Java
synthesis overloads and defaults remain available; the new timing overload is
additive.

## Validation and limitations

- Both requested `cargo check --locked` commands passed.
- Both requested Gradle build/publication tasks passed; BoltFFI regenerated the
  Android bindings from Rust.
- The requested Gradle unit-test tasks completed (`NO-SOURCE` for these
  modules), and the Android instrumentation-test APK assembled successfully.
  Instrumentation tests were not run on a device/emulator in this environment.
- Both normal Rust release test commands passed. The TTS timing-validation and
  reentrancy unit tests passed; the model-backed ignored TTS and ASR tests also
  passed with the packaged model resources.
- The supplied upstream diff at `/home/runner/work/_temp/chibi-upstream.diff`
  and upstream Git directory were inaccessible to the available file/network
  tools (they required an interactive permission grant). The selected Rust
  crate APIs were inspected from the pinned Cargo checkout and compiled, but
  the old/new Rust diff could not be independently reviewed. The GitHub code
  index identified the target commit but returned no JS/TypeScript declaration
  results before rate-limiting further queries. The JS/TypeScript API
  comparison remains an explicit review limitation.
