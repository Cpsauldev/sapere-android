//! Reads a text aloud into a WAV file, and tells how long it takes.
//!
//! `cargo run --release --example speech -- <model> <language> <voice> <output> <text>`

use std::path::Path;
use std::time::Instant;
use std::{env, fs};

use sapere_core::speech::{Failure, Speaker, prepare, split};

fn main() -> Result<(), Failure> {
    let arguments: Vec<_> = env::args().skip(1).collect();
    let [model, language, voice, output, text] = arguments.as_slice() else {
        return Err("model, language, voice, output, text".into());
    };
    let volume = env::var("VOLUME").map_or(Ok(1.0), |volume| volume.parse())?;
    let start = Instant::now();
    let speaker = Speaker::open(Path::new(model))?;
    let rate = speaker.sample_rate();
    println!("Opened in {:?}", start.elapsed());
    let mut samples: Vec<i16> = Vec::new();
    for part in split(text, language) {
        let start = Instant::now();
        let before = samples.len();
        let mut first = None;
        speaker.speak(&text[part.clone()], language, voice, volume, &mut |sound| {
            first.get_or_insert_with(|| start.elapsed());
            samples.extend(sound);
            true
        })?;
        let seconds = (samples.len() - before) as f32 / rate as f32;
        println!(
            "{:.2} of real time, first sound in {:?}, {seconds:.1} s: {}",
            start.elapsed().as_secs_f32() / seconds,
            first.unwrap_or_default(),
            prepare(&text[part], language)
        );
        samples.extend(vec![0; rate as usize / 4]);
    }
    let size = u32::try_from(samples.len() * 2)?;
    let mut wav = Vec::new();
    wav.extend(b"RIFF");
    wav.extend((36 + size).to_le_bytes());
    wav.extend(b"WAVEfmt ");
    wav.extend(16_u32.to_le_bytes());
    wav.extend([1, 0, 1, 0]);
    wav.extend(rate.to_le_bytes());
    wav.extend((rate * 2).to_le_bytes());
    wav.extend([2, 0, 16, 0]);
    wav.extend(b"data");
    wav.extend(size.to_le_bytes());
    wav.extend(samples.iter().flat_map(|sample| sample.to_le_bytes()));
    fs::write(output, wav)?;
    Ok(())
}
