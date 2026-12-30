# Chibi Runtime upstream API update

Previous revision: `238638e7cd3e41da7103c5b9353b23d0d6eef1b4`  
Selected revision: `5108208f8384fe90f5bcc4cec58a6d9a9b08fb5d`

## Upstream API delta

The TTS Rust API now accepts a one-shot timing function after predicting the frame count for each token. It receives the predicted counts at the requested speed and returns the counts used by the remaining synthesis stages. The upstream Wasm API makes this optional and declares the TypeScript shape as `(frames: Uint32Array) => Uint32Array`; callback exceptions propagate, and the callback must not re-enter that synthesizer. The Wasm `hop()` query was also added. The existing `durations()` query predates this revision. The ASR public Rust/Wasm API has no source-level delta between these revisions.

The Android Rust binding preserves the existing `Speaker::synthesize` and `synthesize_with_words` signatures by supplying the identity timing function. It adds `synthesize_with_timing` and `hop_samples`. BoltFFI 0.33.1 generates a native Kotlin callback as `IntArray -> IntArray`; the public wrapper names this interface `ChibiTts.TimingCallback`. The signed Kotlin representation is validated before conversion: the returned count must equal the predicted token count, each value must be non-negative, and the sum must be positive and within the model's `max_frames`. Invalid values become `IllegalArgumentException`. Existing Kotlin/Java synthesis signatures, voice defaults, audio shape, and dictionary behavior are unchanged.

Timing callbacks run synchronously on the synthesis thread for each generated text chunk; long text can be split at the model token limit. They should return one frame count per input token and must not call or wait for another thread to call the same `ChibiTts`. The Rust bridge releases the pronunciation-dictionary mutex before invoking the callback; the Kotlin wrapper rejects same-instance callback re-entry. Without a callback, the identity mapping preserves the previous audio exactly. `frameHopSamples` exposes the model's samples-per-frame value, allowing callers to convert returned frame counts to sample positions and seconds.

Example:

```kotlin
ChibiTts.load().use { tts ->
    val audio = tts.synthesizeWithTiming(
        "今日はいい天気ですね。",
        ChibiTts.TimingCallback { predictedFrames -> predictedFrames },
    )
    val samplesPerFrame = tts.frameHopSamples
}
```

Java can use the same API through the nested functional interface:

```java
try (ChibiTts tts = ChibiTts.Companion.load()) {
    ChibiTts.Audio audio =
        tts.synthesizeWithTiming("こんにちは。", predictedFrames -> predictedFrames);
}
```

The web-only memory controls (`wasm_memory`, `reserve`, `heap`, and `reset_peak`), model introspection used by the web frontend, and the existing ASR browser listener API are not mirrored. The latter predates the selected revision, and these APIs are not required for Android TTS frame timing. The last-call `durations()` getter is also not mirrored: the callback itself receives the chosen frame counts without introducing mutable last-call state into the Android API.

## Model integrity and lifecycle

The selected upstream revision remains pinned in both binding manifests and lockfiles. No model catalog or SHA-256 pin was changed. The Android wrappers continue to own their BoltFFI handles through `AutoCloseable`; timing calls remain synchronous and use the same per-instance serialization as existing synthesis.

## Validation

Checks run for this update:

- `cargo check --locked` for both bindings.
- Debug app build and release publication to the staging repositories for both Android libraries.
- Android unit-test tasks and `:app:assembleDebugAndroidTest` (the unit-test tasks had no JVM test sources).
- Release Rust tests for both bindings, including the ignored model-backed tests with the downloaded resources.

The Android instrumentation APK compiles the Kotlin and Java regression tests, but they were not executed on a device in this run. The test sources cover unchanged audio for identity timing, valid hop access, invalid timing arrays, and callback re-entry; runtime coverage for those Android paths remains a separate-runner limitation. The Rust model-backed test checks unchanged audio for identity timing and changed audio for a valid duration adjustment.
