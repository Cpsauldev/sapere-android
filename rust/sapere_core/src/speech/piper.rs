//! Piper, by the Open Home Foundation: a model for each voice, which is lighter
//! and sounds less natural. It reads sounds instead of letters, and eSpeak NG
//! knows which ones a text has.

use std::collections::HashMap;
use std::fs;
use std::path::Path;
use std::sync::{Arc, Mutex, Once};

use espeak_ng::EspeakNg;
use rten::{Model, RunOptions, ThreadPool, ValueOrView};
use rten_tensor::Tensor;
use rten_tensor::prelude::*;
use serde_json::Value;
use unicode_normalization::UnicodeNormalization;

use super::{Failure, MOST_THREADS, Sink, to_samples};

pub struct Piper {
    model: Model,
    /// The numbers of each sound. Some are two vowels together.
    sounds: HashMap<String, Vec<i32>>,
    speaker_count: u64,
    sample_rate: u32,
    /// How varied the voice is, how long it takes, and how varied its rhythm is.
    scales: [f32; 3],
    reader: Mutex<EspeakNg>,
    threads: Arc<ThreadPool>,
}

impl Piper {
    /// The model has a file with the same name and `.json` next to it.
    pub fn open(path: &Path) -> Result<Self, Failure> {
        let mut details = path.as_os_str().to_owned();
        details.push(".json");
        let details: Value = serde_json::from_slice(&fs::read(details)?)?;
        let language = details["espeak"]["voice"].as_str();
        let scale = |name: &str, usual: f32| {
            let scale = details["inference"][name].as_f64();
            scale.map_or(usual, |scale| scale as f32)
        };
        let sounds = details["phoneme_id_map"].as_object();
        let sounds = sounds.ok_or("the voice has no sounds")?.iter();
        let threads = std::thread::available_parallelism().map_or(1, usize::from);
        Ok(Self {
            // SAFETY of the map inside of it: nothing changes the files once they're downloaded
            model: Model::load_file(path)?,
            sounds: sounds
                .filter_map(|(sound, numbers)| {
                    let numbers = numbers.as_array()?.iter();
                    let numbers = numbers.map(|number| i32::try_from(number.as_i64()?).ok());
                    Some((sound.clone(), numbers.collect::<Option<_>>()?))
                })
                .collect(),
            speaker_count: details["num_speakers"].as_u64().unwrap_or(1),
            sample_rate: details["audio"]["sample_rate"]
                .as_u64()
                .and_then(|rate| u32::try_from(rate).ok())
                .ok_or("the voice has no sample rate")?,
            scales: [
                scale("noise_scale", 0.667),
                scale("length_scale", 1.0),
                scale("noise_w", 0.8),
            ],
            reader: Mutex::new(open_reader(language.ok_or("the voice has no language")?)?),
            threads: Arc::new(ThreadPool::with_num_threads(threads.min(MOST_THREADS))),
        })
    }

    pub fn sample_rate(&self) -> u32 {
        self.sample_rate
    }

    /// The sounds of a text, with its punctuation.
    fn sounds(&self, spoken: &str) -> Result<String, Failure> {
        let reader = self.reader.lock().map_err(|_| "eSpeak NG failed")?;
        let mut sounds = String::new();
        for (part, end) in parts(spoken) {
            if !part.chars().any(char::is_alphanumeric) {
                continue;
            }
            let part = reader.text_to_phonemes(part)?;
            if !sounds.is_empty() {
                sounds.push(' ');
            }
            sounds.push_str(without_languages(&part).trim());
            sounds.extend(end);
        }
        Ok(sounds)
    }

    /// What the model gets for some sounds. Empty if it doesn't know any.
    fn numbers(&self, sounds: &[char]) -> Vec<i32> {
        let of = |sound: &str| self.sounds.get(sound).map_or(&[][..], Vec::as_slice);
        let mut numbers = [of("^"), of("_")].concat();
        let start = numbers.len();
        let mut rest = sounds;
        while !rest.is_empty() {
            let known = [2, 1].into_iter().find_map(|count| {
                let sound: String = rest.get(..count)?.iter().collect();
                Some((count, self.sounds.get(&sound)?))
            });
            if let Some((_, sound)) = known {
                numbers.extend(sound);
                numbers.extend(of("_"));
            }
            rest = &rest[known.map_or(1, |(count, _)| count)..];
        }
        if numbers.len() == start {
            return Vec::new();
        }
        numbers.extend(of("$"));
        numbers
    }

    pub fn speak(
        &self,
        spoken: &str,
        speaker: u32,
        volume: f32,
        sink: Sink,
    ) -> Result<(), Failure> {
        let sounds: Vec<char> = self.sounds(spoken)?.nfd().collect();
        let numbers = self.numbers(&sounds);
        if numbers.is_empty() {
            return Ok(());
        }

        let count = numbers.len();
        let numbers = Tensor::from_data(&[1, count], numbers);
        let count = Tensor::from_data(&[1], vec![i32::try_from(count)?]);
        let scales = Tensor::from_data(&[3], self.scales.to_vec());
        let speaker = Tensor::from_data(&[1], vec![i32::try_from(speaker)?]);
        let mut inputs: Vec<(_, ValueOrView)> = vec![
            (self.model.node_id("input")?, numbers.view().into()),
            (self.model.node_id("input_lengths")?, count.view().into()),
            (self.model.node_id("scales")?, scales.view().into()),
        ];
        if self.speaker_count > 1 {
            inputs.push((self.model.node_id("sid")?, speaker.view().into()));
        }
        let output = *self.model.output_ids().first().ok_or("no output")?;
        let options = RunOptions::default().with_thread_pool(Some(self.threads.clone()));
        let mut outputs = self.model.run(inputs, &[output], Some(options))?;
        let wave: Tensor<f32> = outputs.pop().ok_or("no output")?.try_into()?;
        let wave = wave.to_vec();
        sink(&to_samples(&wave, volume));
        Ok(())
    }
}

fn open_reader(language: &str) -> Result<EspeakNg, espeak_ng::Error> {
    static DATA: Once = Once::new();
    // It isn't in the files of the device
    let folder = Path::new("/espeak-ng-data");
    DATA.call_once(|| {
        for files in [
            espeak_ng_data_phonemes::ALL_FILES,
            espeak_ng_data_dict_de::ALL_FILES,
            espeak_ng_data_dict_en::ALL_FILES,
            espeak_ng_data_dict_es::ALL_FILES,
            espeak_ng_data_dict_fr::ALL_FILES,
        ] {
            espeak_ng::vfs::add_files(folder, files);
        }
    });
    EspeakNg::with_data_dir(language, folder)
}

/// The parts of a text between pauses, with the symbol that ends each one.
fn parts(text: &str) -> impl Iterator<Item = (&str, Option<char>)> {
    text.split_inclusive([',', '.', ';', ':', '!', '?', '…'])
        .map(|part| {
            let end = part.chars().next_back();
            match end {
                Some('…') => (part.trim_end_matches('…'), Some('.')),
                Some(end) if ",.;:!?".contains(end) => (part.trim_end_matches(end), Some(end)),
                _ => (part, None),
            }
        })
}

/// eSpeak NG writes "(en)" before a word that it reads in another language.
fn without_languages(sounds: &str) -> String {
    let mut clean = String::with_capacity(sounds.len());
    let mut is_inside = false;
    for letter in sounds.chars() {
        match letter {
            '(' => is_inside = true,
            ')' => is_inside = false,
            '\n' => clean.push(' '),
            letter if !is_inside => clean.push(letter),
            _ => {}
        }
    }
    clean
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn splits_at_pauses() {
        let found: Vec<_> = parts("Hola, ¿qué tal? Bien… Adiós").collect();
        let expected = [
            ("Hola", Some(',')),
            (" ¿qué tal", Some('?')),
            (" Bien", Some('.')),
            (" Adiós", None),
        ];
        assert_eq!(found, expected);
    }

    #[test]
    fn removes_the_languages() {
        assert_eq!(without_languages("ˈuna (en)wˈɛb(es)\nˈes"), "ˈuna wˈɛb ˈes");
    }

    #[test]
    fn knows_the_sounds_of_each_language() {
        for (language, text, sounds) in [
            ("es", "libro", "lˈiβɾo"),
            ("de", "schön", "ʃˈøːn"),
            ("fr", "bonjour", "bɔ̃ʒˈuʁ"),
            ("en-gb-x-rp", "hello", "həlˈəʊ"),
        ] {
            let reader = open_reader(language).unwrap();
            assert_eq!(reader.text_to_phonemes(text).unwrap().trim(), sounds);
        }
    }
}
