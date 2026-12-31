//! Times opening notes: `cargo run --release --example measure -- NOTE.sbn2...`

use std::hint::black_box;
use std::time::{Duration, Instant};

use sapere_core::note::Note;

const RUNS: usize = 21;

fn median(mut times: Vec<Duration>) -> f64 {
    times.sort();
    times[times.len() / 2].as_secs_f64() * 1000.0
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    println!("read_ms\toutlines_ms\tnote");
    for path in std::env::args().skip(1) {
        let bytes = std::fs::read(&path)?;
        let mut read = Vec::new();
        let mut outlines = Vec::new();
        for _ in 0..RUNS {
            let start = Instant::now();
            let mut note = Note::read(&bytes)?;
            read.push(start.elapsed());

            let start = Instant::now();
            for stroke in note.pages.iter_mut().flat_map(|page| &mut page.strokes) {
                black_box(stroke.outline());
            }
            outlines.push(start.elapsed());
        }
        println!("{:.3}\t{:.3}\t{path}", median(read), median(outlines));
    }
    Ok(())
}
