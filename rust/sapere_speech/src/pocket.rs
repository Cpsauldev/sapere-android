//! Pocket TTS, by Kyutai: a small model for each language, which makes the
//! sound little by little, so it's heard before it's complete.
//!
//! One part writes the sound in a compressed form, twelve times and a half per
//! second, and the other one turns it into sound at the same time. A voice is
//! what the first part remembers after having listened to someone.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::mpsc::{Receiver, channel};
use std::sync::{Arc, Mutex};

use ptts::flow_lm::{NormalRng, StepInput};
use ptts::transformer::{LayerAttentionState, StreamingMHAState, StreamingTransformerState};
use ptts::tts_model::{TTSConfig, TTSModel};
use safetensors::{Dtype, SafeTensors};
use serde_json::Value;
use xn::nn::VB;
use xn::quantized::Q80F32;
use xn::{CPU, CpuDevice, Tensor};

use super::tokens::Tokens;
use super::{Failure, Sink, least_steps, to_samples};

const SAMPLE_RATE: u32 = 24_000;
const FRAMES_PER_SECOND: f32 = 12.5;

const TOKENS: &str = "tokenizer.json";

/// How different two readings of the same text are.
const TEMPERATURE: f32 = 0.3;
const SEED: u64 = 42;

/// How much the tone of a question and of an exclamation is stressed. The models
/// hardly tell some of them apart from other sentences, so what they would do
/// with a dot instead is moved away from: 1 is what they do on their own. With
/// too much they shout, and read some words worse.
const STRESS: (f32, f32) = (1.5, 1.5);
/// The signs mean less to this model, above all the one of exclamations.
const SPANISH_STRESS: (f32, f32) = (2.0, 3.5);

type Sound = Tensor<f32, CpuDevice>;
type Memory = StreamingTransformerState<f32, CpuDevice>;

pub struct Pocket {
    model: TTSModel<Q80F32>,
    tokens: Arc<Tokens>,
    /// The last one that was used.
    voice: Mutex<Option<(PathBuf, Arc<Memory>)>>,
}

/// The model asks for them, but it gets the numbers of the pieces.
struct Unused;

impl ptts::Tokenizer for Unused {
    fn encode(&self, _: &str) -> xn::Result<Vec<u32>> {
        Ok(Vec::new())
    }

    fn decode(&self, _: &[u32]) -> xn::Result<String> {
        Ok(String::new())
    }
}

/// The sizes of the model, which are the same in every language.
fn config() -> Result<TTSConfig, serde_json::Error> {
    serde_json::from_value(serde_json::json!({
        "flow_lm": {
            "d_model": 1024, "num_heads": 16, "num_layers": 6, "dim_feedforward": 4096,
            "max_period": 10000.0, "n_bins": 4000, "lut_dim": 1024, "flow_dim": 512,
            "flow_depth": 6, "ldim": 32,
        },
        "mimi": {
            "channels": 1, "sample_rate": SAMPLE_RATE, "frame_rate": FRAMES_PER_SECOND,
            "dimension": 512, "quantizer_dimension": 32, "quantizer_output_dimension": 512,
            "n_filters": 64, "n_residual_layers": 1, "ratios": [6, 5, 4], "kernel_size": 7,
            "last_kernel_size": 3, "residual_kernel_size": 3, "dilation_base": 2, "compress": 2,
            "transformer_d_model": 512, "transformer_num_heads": 8, "transformer_num_layers": 2,
            "transformer_layer_scale": 0.01, "transformer_context": 249,
            "transformer_max_period": 10000.0, "transformer_dim_feedforward": 2048,
            "downsample_channel_wise": false, "inner_dim": 32,
        },
        "lsd_decode_steps": 1,
        "eos_threshold": -4.0,
        "model_id": null,
    }))
}

/// From the file that Hugging Face uses.
fn read_tokens(bytes: &[u8]) -> Result<Tokens, Failure> {
    let file: Value = serde_json::from_slice(bytes)?;
    let pieces = file["model"]["vocab"].as_array();
    let pieces = pieces.ok_or("the model has no pieces")?.iter();
    let pieces: Option<Vec<_>> = pieces
        .map(|piece| Some((piece[0].as_str()?.to_owned(), piece[1].as_f64()? as f32)))
        .collect();
    Ok(Tokens::new(pieces.ok_or("the model has damaged pieces")?))
}

impl Pocket {
    /// The pieces of the model are in another file next to it.
    pub fn open(path: &Path) -> Result<Self, Failure> {
        let tokens = Arc::new(read_tokens(&fs::read(path.with_file_name(TOKENS))?)?);
        // SAFETY of the map inside of it: nothing changes the files once they're downloaded
        let weights = VB::load_with_key_map(&[path], CPU, ptts::loader::remap_key)?;
        let model = TTSModel::load(
            &weights.root(),
            Box::new(Unused),
            &config()?,
            &Default::default(),
        )?;
        Ok(Self {
            model,
            tokens,
            voice: Mutex::new(None),
        })
    }

    pub fn sample_rate(&self) -> u32 {
        SAMPLE_RATE
    }

    fn voice(&self, path: &Path) -> Result<Arc<Memory>, Failure> {
        let mut last = self.voice.lock().map_err(|_| "a voice failed")?;
        if let Some((_, voice)) = last.as_ref().filter(|(other, _)| other == path) {
            return Ok(voice.clone());
        }
        let voice = Arc::new(read_voice(&fs::read(path)?)?);
        *last = Some((path.to_owned(), voice.clone()));
        Ok(voice)
    }

    /// Gives the sound to `sink` as soon as there is some.
    pub fn speak(
        &self,
        spoken: &str,
        language: &str,
        voice: &Path,
        volume: f32,
        sink: Sink,
    ) -> Result<(), Failure> {
        let voice = self.voice(voice)?;
        let spoken = write_for_model(spoken);
        let tokens = self.tokens.split(&spoken);
        if tokens.is_empty() {
            return Ok(());
        }
        let least = least_steps(&spoken);
        let is_short = spoken.split_whitespace().count() <= 4;
        // What sounds after the last word
        let rest = if is_short { 5 } else { 3 };
        let most = ((tokens.len() as f32 / 3.0 + 2.0) * FRAMES_PER_SECOND).ceil() as usize;
        let used = voice.layer_states.first().map_or(0, |layer| match layer {
            LayerAttentionState::FlowLm(state) => state.current_end,
            LayerAttentionState::Mimi(_) => 0,
        });
        let prompt = |tokens: &[u32]| -> xn::Result<_> {
            let mut state = self.model.init_flow_lm_state(1, 1)?;
            state.flow_lm_state.transformer_state =
                voice.with_seq_budget(used + tokens.len() + most + 1)?;
            self.model.prompt_text_and_bos(&mut state, tokens)?;
            Ok(state)
        };
        let stress = stress(&spoken, language);
        let plain = self.tokens.split(&spoken.replace(['?', '!'], "."));
        let (sender, receiver) = channel::<Sound>();
        std::thread::scope(|scope| {
            let writer = scope.spawn(move || -> xn::Result<()> {
                let mut state = prompt(&tokens)?;
                let mut plain = stress.map(|_| prompt(&plain)).transpose()?;
                let mut random = NormalRng::new(TEMPERATURE, SEED)?;
                let mut previous: Option<Sound> = None;
                let mut end = most;
                let mut frame = 0;
                while frame < end {
                    let input = match &previous {
                        Some(previous) => StepInput::Latent(previous),
                        None => StepInput::Bos { batch: 1 },
                    };
                    let (sound, is_end) = match (&mut plain, stress) {
                        (Some(plain), Some(stress)) => self.model.generate_step_cfg(
                            &mut state,
                            plain,
                            stress,
                            input,
                            &mut random,
                        )?,
                        _ => self.model.generate_step(&mut state, input, &mut random)?,
                    };
                    if is_end && end == most && frame >= least {
                        end = most.min(frame + rest);
                    }
                    // Nobody listens any more
                    if sender.send(sound.clone()).is_err() {
                        break;
                    }
                    previous = Some(sound);
                    frame += 1;
                }
                Ok(())
            });
            let decoded = self.decode(receiver, volume, sink);
            let written = writer.join().map_err(|_| "the model failed")?;
            decoded?;
            Ok(written?)
        })
    }

    fn decode(&self, receiver: Receiver<Sound>, volume: f32, sink: Sink) -> Result<(), Failure> {
        let mut state = self.model.init_mimi_state(1)?;
        let mut is_first = true;
        while let Ok(first) = receiver.recv() {
            let waiting: Vec<_> = std::iter::once(first).chain(receiver.try_iter()).collect();
            let sound = Tensor::cat(&waiting.iter().collect::<Vec<_>>(), 1)?;
            let mut wave = self.model.decode_latent(&sound, &mut state)?.to_vec()?;
            if is_first {
                // It starts with a click
                let fade = SAMPLE_RATE as usize / 200;
                for (index, sample) in wave.iter_mut().take(fade).enumerate() {
                    *sample *= index as f32 / fade as f32;
                }
                is_first = false;
            }
            if !sink(&to_samples(&wave, volume)) {
                break;
            }
        }
        Ok(())
    }
}

fn stress(text: &str, language: &str) -> Option<f32> {
    let (question, exclamation) = match language {
        "es" => SPANISH_STRESS,
        _ => STRESS,
    };
    if text.contains('?') {
        Some(question)
    } else if text.contains('!') {
        Some(exclamation)
    } else {
        None
    }
}

/// It learnt from texts without these symbols, and with whole sentences.
fn write_for_model(spoken: &str) -> String {
    let mut text = String::with_capacity(spoken.len() + 1);
    for letter in spoken.chars() {
        match letter {
            '"' | '«' | '»' | '(' | ')' | '¡' | '¿' | '‹' | '›' => {}
            ';' | ':' => text.push(','),
            letter => text.push(letter),
        }
    }
    // "Hi?", she said
    let mut tidy = String::with_capacity(text.len() + 1);
    for word in text.split_whitespace() {
        let is_pause = word.chars().all(|letter| letter == ',');
        if is_pause && (tidy.is_empty() || tidy.ends_with([',', '.', '!', '?', '…'])) {
            continue;
        }
        if !is_pause && !tidy.is_empty() {
            tidy.push(' ');
        }
        let end = word.trim_end_matches(',');
        tidy.push_str(if end.ends_with(['!', '?', '…']) {
            end
        } else {
            word
        });
    }
    let mut letters = tidy.chars();
    let first = letters.next().into_iter().flat_map(char::to_uppercase);
    let mut text: String = first.chain(letters).collect();
    if text.ends_with(',') {
        text.pop();
    }
    if text.ends_with(char::is_alphanumeric) {
        text.push('.');
    }
    text
}

fn read_voice(bytes: &[u8]) -> Result<Memory, Failure> {
    let file = SafeTensors::deserialize(bytes)?;
    let mut layer_states = Vec::new();
    for layer in 0.. {
        let name = format!("transformer.layers.{layer}.self_attn");
        let Ok(memory) = file.tensor(&format!("{name}/cache")) else {
            break;
        };
        let &[2, 1, room, heads, size] = memory.shape() else {
            return Err("damaged voice".into());
        };
        let used = match file.tensor(&format!("{name}/offset")) {
            Ok(used) => match (used.dtype(), used.data().as_chunks::<8>().0) {
                (Dtype::I64, [used, ..]) => usize::try_from(i64::from_le_bytes(*used))?,
                _ => return Err("damaged voice".into()),
            },
            Err(_) => room,
        };
        let numbers = read_numbers(memory.dtype(), memory.data())?;
        let half = room * heads * size;
        if used > room || numbers.len() != 2 * half {
            return Err("damaged voice".into());
        }
        let part = |start: usize| {
            let numbers = numbers[start..start + used * heads * size].to_vec();
            Tensor::from_vec(numbers, (1, used, heads, size), &CPU)
        };
        layer_states.push(LayerAttentionState::FlowLm(StreamingMHAState {
            k_cache: part(0)?,
            v_cache: part(half)?,
            current_end: used,
            ring: None,
        }));
    }
    if layer_states.is_empty() {
        return Err("damaged voice".into());
    }
    Ok(StreamingTransformerState { layer_states })
}

fn read_numbers(kind: Dtype, bytes: &[u8]) -> Result<Vec<f32>, Failure> {
    let halves = || bytes.as_chunks::<2>().0.iter().copied();
    Ok(match kind {
        Dtype::F32 => {
            let numbers = bytes.as_chunks::<4>().0.iter();
            numbers.map(|bytes| f32::from_le_bytes(*bytes)).collect()
        }
        Dtype::BF16 => halves()
            .map(|bytes| f32::from_bits(u32::from(u16::from_le_bytes(bytes)) << 16))
            .collect(),
        _ => return Err("damaged voice".into()),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn writes_for_the_model() {
        assert_eq!(write_for_model("¿vienes?"), "Vienes?");
        assert_eq!(write_for_model("\"Hi?\", she said"), "Hi? she said.");
        assert_eq!(write_for_model("(uno); dos: tres"), "Uno, dos, tres.");
        assert_eq!(write_for_model("él"), "Él.");
        assert_eq!(write_for_model("«»"), "");
    }

    #[test]
    fn stresses_what_is_not_a_plain_sentence() {
        assert_eq!(stress("Vienes. No", "es"), None);
        assert_eq!(stress("Vienes? dijo.", "es"), Some(SPANISH_STRESS.0));
        assert_eq!(stress("Ven!", "es"), Some(SPANISH_STRESS.1));
        assert_eq!(stress("Ven! Me oyes?", "es"), Some(SPANISH_STRESS.0));
        assert_eq!(stress("Come!", "en"), Some(STRESS.1));
    }

    #[test]
    fn has_a_valid_config() {
        assert!(config().unwrap().validate().is_ok());
    }

    #[test]
    fn rejects_damaged_voices() {
        assert!(read_voice(b"nothing").is_err());
        assert!(read_voice(b"\x02\0\0\0\0\0\0\0{}").is_err());
    }
}
