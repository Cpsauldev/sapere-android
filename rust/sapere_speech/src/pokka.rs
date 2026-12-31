//! Pokka, by bgub: one small model for many languages, with an intonation that
//! suits books. A voice is a few seconds of someone who reads, in the form that
//! the model understands.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

use pokka_core::{BpeTokenizer, GenParams, PokkaModel};
use safetensors::{Dtype, SafeTensors};

use super::{Failure, Sink, least_steps, to_samples};

const SAMPLE_RATE: u32 = 24_000;

/// The sizes of the model. The file that comes with it says the same.
const CONFIG: &str = include_str!("pokka.json");

/// The pieces of the model are in another file next to it.
const TOKENS: &str = "tokenizer-v5.json";

/// How many numbers there are in each part of a voice.
const VOICE_SIZE: usize = 32;

/// Each step is 0.08 seconds long. It has never needed so many.
const MOST_STEPS: usize = 300;

/// It says that it has ended a bit before the last word does.
const LAST_STEPS: usize = 4;

/// How each reading starts. With others, more words lose a letter.
const SEED: u64 = 2;

struct Voice {
    parts: usize,
    numbers: Vec<f32>,
}

pub struct Pokka {
    model: PokkaModel,
    tokens: BpeTokenizer,
    /// The last one that was used.
    voice: Mutex<Option<(PathBuf, Arc<Voice>)>>,
}

impl Pokka {
    /// If the model in `path` is for this.
    pub fn is_in(path: &Path) -> bool {
        path.with_file_name(TOKENS).exists()
    }

    pub fn open(path: &Path) -> Result<Self, Failure> {
        let tokens = fs::read_to_string(path.with_file_name(TOKENS))?;
        Ok(Self {
            model: PokkaModel::open(CONFIG, path)?,
            tokens: BpeTokenizer::from_json_str(&tokens)?,
            voice: Mutex::new(None),
        })
    }

    pub fn sample_rate(&self) -> u32 {
        SAMPLE_RATE
    }

    fn voice(&self, path: &Path) -> Result<Arc<Voice>, Failure> {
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
        let language = self.tokens.token_to_id(&format!("<|lang:{language}|>"));
        let language = language.ok_or("the model doesn't know the language")?;
        let mut tokens = vec![language];
        tokens.extend(self.tokens.encode_literal(&double(spoken)));
        let how = GenParams {
            min_steps_before_eos: least_steps(spoken),
            max_steps: (tokens.len() * 4 + 20).clamp(32, MOST_STEPS),
            steps_after_eos: LAST_STEPS,
            seed: SEED,
            ..GenParams::default()
        };
        let mut pauses = Pauses::new(spoken);
        self.model
            .stream_until(&tokens, &voice.numbers, voice.parts, &how, None, |sound| {
                let sound = pauses.shorten(sound);
                let is_heard = sound.is_empty() || sink(&to_samples(&sound, volume));
                is_heard && !pauses.is_over
            });
        Ok(())
    }
}

/// With a double sign, the tone of a question is clearer.
fn double(spoken: &str) -> String {
    let mut output = String::with_capacity(spoken.len() + 4);
    for letter in spoken.chars() {
        match letter {
            '?' if output.ends_with('?') => {}
            '?' => output.push_str("??"),
            _ => output.push(letter),
        }
    }
    output
}

/// Shortens the silences of the model, which are too long at times, and finds
/// out when it goes on talking after the end.
struct Pauses {
    /// What doesn't fill a step yet.
    rest: Vec<f32>,
    silence: Vec<f32>,
    /// A silence that is longer than this is the end.
    longest: usize,
    has_begun: bool,
    is_over: bool,
}

impl Pauses {
    const STEP: usize = SAMPLE_RATE as usize / 100;
    const SILENCE: f32 = 0.005;

    /// Of silence before the first word.
    const START: usize = SAMPLE_RATE as usize * 3 / 100;
    /// Between words.
    const MOST: usize = SAMPLE_RATE as usize * 6 / 10;

    fn new(spoken: &str) -> Self {
        let is_simple = !spoken
            .trim_end_matches(|letter: char| !letter.is_alphanumeric())
            .contains([',', '.', ';', ':', '!', '?', '…', '—', '–']);
        let longest = match spoken.chars().count() {
            _ if !is_simple => usize::MAX,
            0..=24 => SAMPLE_RATE as usize * 4 / 10,
            _ => SAMPLE_RATE as usize * 9 / 10,
        };
        Self {
            rest: Vec::new(),
            silence: Vec::new(),
            longest,
            has_begun: false,
            is_over: false,
        }
    }

    /// The silence at the end stays inside, so it's never heard.
    fn shorten(&mut self, sound: &[f32]) -> Vec<f32> {
        self.rest.extend(sound);
        let ready = self.rest.len() / Self::STEP * Self::STEP;
        let steps: Vec<f32> = self.rest.drain(..ready).collect();
        let mut heard = Vec::with_capacity(ready);
        for step in steps.chunks(Self::STEP) {
            let power = step.iter().map(|value| value * value).sum::<f32>();
            if power <= Self::SILENCE * Self::SILENCE * Self::STEP as f32 {
                self.silence.extend(step);
                if self.has_begun && self.silence.len() >= self.longest {
                    self.is_over = true;
                    break;
                }
                continue;
            }
            let most = if self.has_begun {
                Self::MOST
            } else {
                Self::START
            };
            // The middle goes, so neither side is cut
            let extra = self.silence.len().saturating_sub(most);
            if extra > 0 {
                let start = if self.has_begun { most / 2 } else { 0 };
                self.silence.drain(start..start + extra);
            }
            heard.append(&mut self.silence);
            heard.extend(step);
            self.has_begun = true;
        }
        heard
    }
}

fn read_voice(bytes: &[u8]) -> Result<Voice, Failure> {
    let file = SafeTensors::deserialize(bytes)?;
    let voice = file.tensor("voice_latents")?;
    let (&[parts, VOICE_SIZE], Dtype::F32) = (voice.shape(), voice.dtype()) else {
        return Err("damaged voice".into());
    };
    let numbers = voice.data().as_chunks::<4>().0.iter();
    Ok(Voice {
        parts,
        numbers: numbers.map(|bytes| f32::from_le_bytes(*bytes)).collect(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const SECOND: usize = SAMPLE_RATE as usize;

    #[test]
    fn has_a_valid_config() {
        assert!(serde_json::from_str::<pokka_core::config::BundleConfig>(CONFIG).is_ok());
    }

    #[test]
    fn stresses_questions() {
        assert_eq!(double("¿Vienes? ¿Sí?? ¡No!"), "¿Vienes?? ¿Sí?? ¡No!");
    }

    #[test]
    fn shortens_silences() {
        let mut pauses = Pauses::new("Hola, mundo.");
        let mut sound = vec![0.0; SECOND];
        sound.extend(vec![0.1; SECOND]);
        sound.extend(vec![0.0; SECOND * 2]);
        sound.extend(vec![0.1; SECOND]);
        sound.extend(vec![0.0; SECOND]);
        let mut heard = Vec::new();
        for part in sound.chunks(1_001) {
            heard.extend(pauses.shorten(part));
        }
        assert_eq!(heard.len(), Pauses::START + SECOND * 2 + Pauses::MOST);
        assert!(!pauses.is_over);
    }

    #[test]
    fn keeps_short_silences() {
        let mut pauses = Pauses::new("Hola, mundo.");
        let step = Pauses::STEP;
        let sound = [vec![0.1; step], vec![0.0; step], vec![0.1; step]].concat();
        assert_eq!(pauses.shorten(&sound), sound);
    }

    #[test]
    fn stops_after_a_short_text() {
        let mut pauses = Pauses::new("¡Hola!");
        assert_eq!(pauses.shorten(&vec![0.1; SECOND]).len(), SECOND);
        assert!(pauses.shorten(&vec![0.0; SECOND / 2]).is_empty());
        assert!(pauses.is_over);
    }

    #[test]
    fn rejects_damaged_voices() {
        assert!(read_voice(b"nothing").is_err());
    }
}
