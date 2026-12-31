//! Reads text aloud with a voice model, without a connection.
//!
//! There are three kinds, which the app downloads apart: Pocket TTS, which sounds
//! natural, Pokka, which has a better intonation, and Piper, which is lighter.
//! [`split`] and [`prepare`] are about the text, and the same for all.
//!
//! It knows nothing about the rest of Sapere, because D'Voile uses it too,
//! without the `piper` feature.

mod numbers;
#[cfg(feature = "piper")]
mod piper;
mod pocket;
mod pokka;
mod text;
mod tokens;

use std::error::Error;
use std::path::Path;

pub use text::{prepare, split};

#[cfg(feature = "piper")]
use piper::Piper;
use pocket::Pocket;
use pokka::Pokka;

pub type Failure = Box<dyn Error>;

/// Gets each part of a sound as soon as it's made. It returns false to stop.
pub type Sink<'a> = &'a mut dyn FnMut(&[i16]) -> bool;

/// More threads than this end up on the slow cores of a phone, and the others wait for them.
#[cfg(feature = "piper")]
const MOST_THREADS: usize = 4;

enum Kind {
    Pocket(Box<Pocket>),
    Pokka(Box<Pokka>),
    #[cfg(feature = "piper")]
    Piper(Box<Piper>),
}

pub struct Speaker(Kind);

impl Speaker {
    /// Opens a model. It fails if a file is missing or damaged.
    pub fn open(path: &Path) -> Result<Self, Failure> {
        Ok(Self(match path.extension() {
            _ if Pokka::is_in(path) => Kind::Pokka(Box::new(Pokka::open(path)?)),
            Some(kind) if kind == "safetensors" => Kind::Pocket(Box::new(Pocket::open(path)?)),
            #[cfg(feature = "piper")]
            _ => Kind::Piper(Box::new(Piper::open(path)?)),
            #[cfg(not(feature = "piper"))]
            _ => return Err("there are no voices of this kind".into()),
        }))
    }

    /// How many samples there are in a second. They have one channel.
    pub fn sample_rate(&self) -> u32 {
        match &self.0 {
            Kind::Pocket(pocket) => pocket.sample_rate(),
            Kind::Pokka(pokka) => pokka.sample_rate(),
            #[cfg(feature = "piper")]
            Kind::Piper(piper) => piper.sample_rate(),
        }
    }

    /// Reads a short text. The voice is a file for Pocket TTS and Pokka, and
    /// the number of who speaks for Piper. Each one has its own volume, so `volume` evens
    /// them out.
    pub fn speak(
        &self,
        text: &str,
        language: &str,
        voice: &str,
        volume: f32,
        sink: Sink,
    ) -> Result<(), Failure> {
        let spoken = prepare(text, language);
        if spoken.is_empty() {
            return Ok(());
        }
        match &self.0 {
            Kind::Pocket(pocket) => pocket.speak(&spoken, language, Path::new(voice), volume, sink),
            Kind::Pokka(pokka) => pokka.speak(&spoken, language, Path::new(voice), volume, sink),
            #[cfg(feature = "piper")]
            Kind::Piper(piper) => piper.speak(&spoken, voice.parse()?, volume, sink),
        }
    }
}

/// How many steps of 0.08 seconds a text takes at least. Before that, Pocket TTS
/// and Pokka can seem to have ended: before they start to talk and, at times,
/// after a question or an exclamation, and what comes next would never be heard.
fn least_steps(spoken: &str) -> usize {
    const LEAST: usize = 6;
    let has_more = spoken
        .rsplit_once(['?', '!'])
        .is_some_and(|(_, next)| next.contains(char::is_alphanumeric));
    if !has_more {
        return LEAST;
    }
    // Nobody talks as fast as this
    let letters = spoken.chars().filter(|letter| letter.is_alphanumeric());
    LEAST + letters.count() * 3 / 4
}

fn to_samples(wave: &[f32], volume: f32) -> Vec<i16> {
    wave.iter()
        .map(|value| ((value * volume).clamp(-1.0, 1.0) * 32767.0) as i16)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn does_not_end_after_a_question() {
        assert_eq!(least_steps("Era tarde. ¿Vienes?"), 6);
        assert_eq!(least_steps("¿Vienes? dijo él."), 6 + 9);
    }
}
