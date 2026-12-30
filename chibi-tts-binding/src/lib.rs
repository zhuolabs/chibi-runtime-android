mod frontend;

use std::{
    collections::HashMap,
    sync::{
        Mutex,
        atomic::{AtomicBool, Ordering},
    },
};

use chibi_core::gguf;
use chibi_tts::model::{Model as VoiceModel, Options};
use chibi_yomi::{layer1::layer1, model::Model as ReadingModel, words::Words};
use unicode_normalization::UnicodeNormalization;

boltffi::scaffolding!();

self_cell::self_cell! {
    struct Voice {
        owner: Vec<u8>,
        #[covariant]
        dependent: VoiceModel,
    }
}
self_cell::self_cell! {
    struct Reader {
        owner: Vec<u8>,
        #[covariant]
        dependent: ReadingModel,
    }
}

#[boltffi::error]
#[derive(Debug, thiserror::Error)]
pub enum SynthesisError {
    #[error("{reason}")]
    Failed { reason: String },
}

impl From<String> for SynthesisError {
    fn from(reason: String) -> Self {
        Self::Failed { reason }
    }
}

#[boltffi::data]
pub struct Audio {
    pub pcm16: Vec<u8>,
    pub sample_rate: u32,
}

/// A word with its katakana reading and optional accent mark.
#[boltffi::data]
pub struct Pronunciation {
    pub word: String,
    pub reading: String,
}

#[boltffi::export]
pub struct Speaker {
    voice: Voice,
    reader: Reader,
    words: Mutex<Words>,
    ids: HashMap<String, usize>,
    timing_callback_active: AtomicBool,
}

#[boltffi::export]
impl Speaker {
    pub fn new(
        voice: Vec<u8>,
        reader: Vec<u8>,
        dictionary: String,
    ) -> Result<Self, SynthesisError> {
        let voice = Voice::try_new(voice, |bytes| VoiceModel::new(&gguf::read(bytes)?))?;
        let reader = Reader::try_new(reader, |bytes| ReadingModel::new(&gguf::read(bytes)?))?;
        let words = Words::parse(&dictionary.nfkc().collect::<String>())?;
        let ids = voice
            .borrow_dependent()
            .config
            .symbols
            .iter()
            .cloned()
            .enumerate()
            .map(|(id, symbol)| (symbol, id))
            .collect();
        Ok(Self {
            voice,
            reader,
            words: Mutex::new(words),
            ids,
            timing_callback_active: AtomicBool::new(false),
        })
    }

    pub fn voices(&self) -> Vec<String> {
        self.voice.borrow_dependent().config.voices.clone()
    }

    pub fn add_word(&self, word: String, reading: String) -> Result<(), SynthesisError> {
        let mut words = self
            .words
            .lock()
            .map_err(|_| "Pronunciation dictionary lock poisoned".to_owned())?;
        words.add(
            &word.nfkc().collect::<String>(),
            &reading.nfkc().collect::<String>(),
        )?;
        Ok(())
    }

    pub fn add_dictionary(&self, dictionary: String) -> Result<(), SynthesisError> {
        let entries = Words::parse(&dictionary.nfkc().collect::<String>())?;
        let mut words = self
            .words
            .lock()
            .map_err(|_| "Pronunciation dictionary lock poisoned".to_owned())?;
        words.extend(entries);
        Ok(())
    }

    pub fn synthesize(&self, text: String, voice: Option<String>) -> Result<Audio, SynthesisError> {
        self.synthesize_inner(text, voice, Vec::new(), None)
    }

    pub fn synthesize_with_words(
        &self,
        text: String,
        voice: Option<String>,
        pronunciations: Vec<Pronunciation>,
    ) -> Result<Audio, SynthesisError> {
        self.synthesize_inner(text, voice, pronunciations, None)
    }

    /// Adjusts predicted frame counts once per synthesized segment, including edge tokens.
    /// Return one duration per predicted token; zero is allowed for an individual token, but
    /// the total must be in `1..=max_frames`. Callbacks must not re-enter synthesis.
    pub fn synthesize_with_timing(
        &self,
        text: String,
        voice: Option<String>,
        pronunciations: Vec<Pronunciation>,
        timing: impl Fn(Vec<usize>) -> Vec<usize>,
    ) -> Result<Audio, SynthesisError> {
        self.synthesize_inner(text, voice, pronunciations, Some(&timing))
    }

    fn synthesize_inner(
        &self,
        text: String,
        voice: Option<String>,
        pronunciations: Vec<Pronunciation>,
        timing: Option<&dyn Fn(Vec<usize>) -> Vec<usize>>,
    ) -> Result<Audio, SynthesisError> {
        if self.timing_callback_active.load(Ordering::Acquire) {
            return Err("Synthesis cannot be re-entered from a timing callback"
                .to_owned()
                .into());
        }
        if text.chars().take(2001).count() > 2000 {
            return Err("読み上げる文章は2000文字以内にしてください。"
                .to_owned()
                .into());
        }
        let model = self.voice.borrow_dependent();
        let voice = match voice.as_deref() {
            Some(name) => model
                .config
                .voices
                .iter()
                .position(|voice| voice == name)
                .ok_or_else(|| format!("利用できない声です: {name}"))?,
            None => 0,
        };
        let options = Options {
            voice,
            speed: 1.0,
            pitch_shift: 0.0,
            pitch_range: 1.0,
            seed: 0,
        };
        let mut given = Words::default();
        for entry in pronunciations {
            given.add(
                &entry.word.nfkc().collect::<String>(),
                &entry.reading.nfkc().collect::<String>(),
            )?;
        }
        let words = self
            .words
            .lock()
            .map_err(|_| "Pronunciation dictionary lock poisoned".to_owned())?
            .clone();
        let normalized: String = text.nfkc().collect();
        let mut samples = Vec::new();
        for sentence in normalized.split_inclusive(['。', '!', '?', '…', '\n']) {
            self.append_sentence(
                sentence.trim(),
                &options,
                &words,
                &given,
                timing,
                &mut samples,
            )?;
        }
        if samples.is_empty() {
            return Err("読み上げる日本語の文章を入力してください。"
                .to_owned()
                .into());
        }
        let peak = samples
            .iter()
            .fold(0.99_f32, |peak, sample| peak.max(sample.abs()));
        let scale = 32767.0 * 0.99 / peak;
        let pcm16 = samples
            .into_iter()
            .flat_map(|sample| ((sample * scale).round() as i16).to_le_bytes())
            .collect();
        Ok(Audio {
            pcm16,
            sample_rate: self.voice.borrow_dependent().config.sample_rate as u32,
        })
    }
}

impl Speaker {
    fn append_sentence(
        &self,
        sentence: &str,
        options: &Options,
        words: &Words,
        given: &Words,
        timing: Option<&dyn Fn(Vec<usize>) -> Vec<usize>>,
        samples: &mut Vec<f32>,
    ) -> Result<(), String> {
        if !sentence.chars().any(char::is_alphanumeric) {
            return Ok(());
        }

        let (text, spans) = words.find(sentence, given);
        let model = self.voice.borrow_dependent();
        let read = self
            .reader
            .borrow_dependent()
            .read(&text, &spans)
            .and_then(|out| layer1(&text, &out.tokens, &out.long));
        let layer = match read {
            Ok(layer) if layer.symbols.len() <= model.config.max_tokens.saturating_sub(12) => layer,
            other => {
                let middle = sentence.chars().count().div_ceil(2);
                let split = sentence.char_indices().nth(middle).map(|(index, _)| index);
                let Some(split) = split else {
                    return Err(other
                        .err()
                        .unwrap_or_else(|| "The reading exceeds the model limit".into()));
                };
                let (first, second) = sentence.split_at(split);
                self.append_sentence(first, options, words, given, timing, samples)?;
                return self.append_sentence(second, options, words, given, timing, samples);
            }
        };
        if layer.symbols.len() <= 3 {
            return Ok(());
        }
        let mut symbols = layer.symbols;
        frontend::devoice(&mut symbols, &layer.pitch);
        let unknown = self
            .ids
            .get("<unk>")
            .copied()
            .ok_or("Missing <unk> token")?;
        let ids: Vec<_> = symbols
            .iter()
            .map(|symbol| self.ids.get(symbol).copied().unwrap_or(unknown))
            .collect();
        let pitch: Vec<_> = layer
            .pitch
            .into_iter()
            .map(|value| {
                if model.config.pitch_values == 3 && value == 3 {
                    2
                } else {
                    value as usize
                }
            })
            .collect();
        let output = model.synthesize(&ids, &pitch, options, None, None, |predicted| {
            let durations = if let Some(timing) = timing {
                let _guard = TimingCallbackGuard::enter(&self.timing_callback_active)?;
                timing(predicted)
            } else {
                predicted
            };
            validate_durations(&durations, ids.len(), model.config.max_frames)?;
            Ok::<_, String>(durations)
        })?;
        samples.extend(output.audio);
        Ok(())
    }
}

struct TimingCallbackGuard<'a>(&'a AtomicBool);

impl<'a> TimingCallbackGuard<'a> {
    fn enter(active: &'a AtomicBool) -> Result<Self, String> {
        active
            .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
            .map(|_| Self(active))
            .map_err(|_| "A timing callback is already active".to_owned())
    }
}

impl Drop for TimingCallbackGuard<'_> {
    fn drop(&mut self) {
        self.0.store(false, Ordering::Release);
    }
}

fn validate_durations(
    durations: &[usize],
    token_count: usize,
    max_frames: usize,
) -> Result<(), String> {
    if durations.len() != token_count {
        return Err("expected a duration for each token".to_owned());
    }
    let frames = durations
        .iter()
        .try_fold(0usize, |total, &duration| total.checked_add(duration))
        .ok_or_else(|| "duration total overflow".to_owned())?;
    if frames == 0 || frames > max_frames {
        return Err(
            "the utterance has no frames or more than max_frames: split the text".to_owned(),
        );
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::{fs, path::PathBuf};

    #[test]
    fn timing_callback_guard_rejects_reentrancy_and_recovers() {
        let active = AtomicBool::new(false);
        let guard = TimingCallbackGuard::enter(&active).unwrap();
        assert!(TimingCallbackGuard::enter(&active).is_err());
        drop(guard);
        assert!(TimingCallbackGuard::enter(&active).is_ok());
    }

    #[test]
    fn timing_validation_rejects_mismatched_counts_and_invalid_totals() {
        assert!(validate_durations(&[1], 2, 10).is_err());
        assert!(validate_durations(&[], 0, 10).is_err());
        assert!(validate_durations(&[usize::MAX, 1], 2, 10).is_err());
        assert!(validate_durations(&[11], 1, 10).is_err());
        assert!(validate_durations(&[0, 2], 2, 10).is_ok());
    }

    #[test]
    #[ignore = "requires chibi model assets, set CHIBI_MODEL_DIR"]
    fn synthesizes_japanese_presets() {
        let dir = PathBuf::from(std::env::var_os("CHIBI_MODEL_DIR").unwrap());
        let speaker = Speaker::new(
            fs::read(dir.join("chibi-tts-int4.gguf")).unwrap(),
            fs::read(dir.join("chibi-yomi-int4.gguf")).unwrap(),
            fs::read_to_string(dir.join("words.tsv")).unwrap(),
        )
        .unwrap();
        let short = speaker
            .synthesize("おはようございます。".into(), None)
            .unwrap();
        let unchanged_timing = speaker
            .synthesize_with_timing(
                "おはようございます。".into(),
                None,
                Vec::new(),
                |predicted| predicted,
            )
            .unwrap();
        assert_eq!(short.pcm16, unchanged_timing.pcm16);
        let adjusted_timing = speaker
            .synthesize_with_timing(
                "おはようございます。".into(),
                None,
                Vec::new(),
                |predicted| predicted.into_iter().map(|frames| frames * 2).collect(),
            )
            .unwrap();
        assert!(adjusted_timing.pcm16.len() > short.pcm16.len());
        assert!(
            speaker
                .synthesize_with_timing(
                    "おはようございます。".into(),
                    None,
                    Vec::new(),
                    |_| Vec::new(),
                )
                .is_err()
        );
        assert!(
            speaker
                .synthesize_with_timing(
                    "おはようございます。".into(),
                    None,
                    Vec::new(),
                    |predicted| vec![usize::MAX; predicted.len()],
                )
                .is_err()
        );
        let reentry_rejected = AtomicBool::new(false);
        speaker
            .synthesize_with_timing(
                "おはようございます。".into(),
                None,
                Vec::new(),
                |predicted| {
                    reentry_rejected.store(
                        speaker
                            .synthesize("おはようございます。".into(), None)
                            .is_err(),
                        Ordering::Release,
                    );
                    predicted
                },
            )
            .unwrap();
        assert!(reentry_rejected.load(Ordering::Acquire));
        let dictionary_update_allowed = AtomicBool::new(false);
        speaker
            .synthesize_with_timing(
                "おはようございます。".into(),
                None,
                Vec::new(),
                |predicted| {
                    dictionary_update_allowed.store(
                        speaker.add_word("深津".into(), "フカ'ツ".into()).is_ok(),
                        Ordering::Release,
                    );
                    predicted
                },
            )
            .unwrap();
        assert!(dictionary_update_allowed.load(Ordering::Acquire));

        let long = speaker.synthesize(
            "雨が上がると、窓からやわらかな光が差し込みました。駅までの道には小さな水たまりがいくつもあり、青空が映っています。帰りには商店街のパン屋に寄って、明日の朝ごはんを買うつもりです。".into(),
            None,
        ).unwrap();
        assert!(short.sample_rate > 0);
        assert!(short.pcm16.len() > 2 && short.pcm16.iter().any(|&byte| byte != 0));
        assert!(long.pcm16.len() > short.pcm16.len());
        assert!(speaker.synthesize("。".into(), None).is_err());

        // A persistent reading changes the audio; utterance-only overrides do not mutate it.
        let text = "深津です。";
        speaker.add_word("深津".into(), "フカ'ツ".into()).unwrap();
        let persistent = speaker.synthesize(text.into(), None).unwrap();
        let different_reading = speaker
            .synthesize_with_words(
                text.into(),
                None,
                vec![Pronunciation {
                    word: "深津".into(),
                    reading: "ミ'ズノ".into(),
                }],
            )
            .unwrap();
        let different_accent = speaker
            .synthesize_with_words(
                text.into(),
                None,
                vec![Pronunciation {
                    word: "深津".into(),
                    reading: "'フカツ".into(),
                }],
            )
            .unwrap();
        assert_ne!(persistent.pcm16, different_reading.pcm16);
        assert_ne!(persistent.pcm16, different_accent.pcm16);
        assert_eq!(
            persistent.pcm16,
            speaker.synthesize(text.into(), None).unwrap().pcm16
        );
        speaker
            .add_dictionary("chibi-yomi-words 3\n深津\tミ'ズノ\n".into())
            .unwrap();
        assert_eq!(
            different_reading.pcm16,
            speaker.synthesize(text.into(), None).unwrap().pcm16
        );
        assert!(speaker.add_word("深津".into(), "invalid".into()).is_err());
        assert!(speaker.add_dictionary("invalid".into()).is_err());
        assert_eq!(
            different_reading.pcm16,
            speaker.synthesize(text.into(), None).unwrap().pcm16
        );
        assert!(
            speaker
                .synthesize_with_words(
                    text.into(),
                    None,
                    vec![Pronunciation {
                        word: "深津".into(),
                        reading: "invalid".into()
                    }],
                )
                .is_err()
        );

        let voices = speaker.voices();
        assert!(voices.len() >= 2);
        let first = speaker
            .synthesize("おはようございます。".into(), Some(voices[0].clone()))
            .unwrap();
        let second = speaker
            .synthesize("おはようございます。".into(), Some(voices[1].clone()))
            .unwrap();
        assert_eq!(short.pcm16, first.pcm16);
        assert_ne!(first.pcm16, second.pcm16);
        assert!(
            speaker
                .synthesize("おはようございます。".into(), Some("unknown".into()))
                .is_err()
        );
    }
}
