use std::{sync::Arc, time::Instant};

use chibi_asr::model::Model;
use chibi_core::gguf;

uniffi::setup_scaffolding!();
include!(concat!(
    env!("OUT_DIR"),
    "/uniffi_bindgen_kotlin_jni.uniffi.rs"
));

self_cell::self_cell! {
    struct RecognizerModel {
        owner: Vec<u8>,
        #[covariant]
        dependent: Model,
    }
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum RecognitionError {
    #[error("{reason}")]
    Failed { reason: String },
}

#[derive(uniffi::Record)]
pub struct Recognition {
    pub text: String,
    pub kana: String,
}

#[derive(uniffi::Object)]
pub struct Recognizer {
    model: RecognizerModel,
}

#[uniffi::export]
impl Recognizer {
    #[uniffi::constructor]
    pub fn new(weights: Vec<u8>) -> Result<Arc<Self>, RecognitionError> {
        let model = RecognizerModel::try_new(weights, |bytes| Model::new(&gguf::read(bytes)?))
            .map_err(|reason| RecognitionError::Failed { reason })?;
        Ok(Arc::new(Self { model }))
    }

    pub fn recognize(&self, audio: Vec<u8>) -> Result<Recognition, RecognitionError> {
        if audio.is_empty() || audio.len() % 2 != 0 || audio.len() > 30 * 16_000 * 2 {
            return Err(RecognitionError::Failed {
                reason: "Expected up to 30 seconds of mono 16 kHz PCM16 audio".to_owned(),
            });
        }
        let samples: Vec<_> = audio
            .chunks_exact(2)
            .map(|sample| f32::from(i16::from_le_bytes([sample[0], sample[1]])) / 32768.0)
            .collect();
        let start = Instant::now();
        let result = self
            .model
            .borrow_dependent()
            .recognize(&samples, &|| start.elapsed().as_secs_f64() * 1000.0);
        Ok(Recognition {
            text: result.sel,
            kana: result.kana,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    #[ignore = "requires chibi model assets, set CHIBI_MODEL_DIR"]
    fn recognizes_silence_with_bundled_model() {
        let model = std::path::PathBuf::from(std::env::var_os("CHIBI_MODEL_DIR").unwrap())
            .join("chibi-asr-int8.gguf");
        let recognizer = Recognizer::new(std::fs::read(model).unwrap()).unwrap();
        let result = recognizer.recognize(vec![0; 16_000 * 2]).unwrap();
        assert!(
            result.text.trim().is_empty(),
            "unexpected speech: {}",
            result.text
        );
        assert!(recognizer.recognize(vec![0]).is_err());
    }
}
