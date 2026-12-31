//! Converts a dictionary and looks up words: `dictionary <list.jsonl | folder of StarDict> <output> <words>...`

use std::path::{Path, PathBuf};
use std::time::Instant;

use sapere_core::dictionary::{Dictionary, convert_list, convert_stardict};

fn main() -> std::io::Result<()> {
    let arguments: Vec<_> = std::env::args().skip(1).collect();
    let (input, output) = (Path::new(&arguments[0]), Path::new(&arguments[1]));
    let start = Instant::now();
    let count = if input.is_dir() {
        let find = |extension: &str| -> Option<PathBuf> {
            std::fs::read_dir(input)
                .ok()?
                .flatten()
                .map(|entry| entry.path())
                .find(|path| path.extension().is_some_and(|it| it == extension))
        };
        convert_stardict(
            &std::fs::read_to_string(find("ifo").unwrap())?,
            &find("idx").unwrap(),
            find("syn").as_deref(),
            &find("dict").unwrap(),
            output,
        )?
    } else {
        convert_list(input, output)?
    };
    println!(
        "{count} words, {} bytes, {:?}",
        output.metadata()?.len(),
        start.elapsed()
    );
    for word in &arguments[2..] {
        let start = Instant::now();
        let found = Dictionary::open(output)?.look_up(word)?;
        println!("{word}: {:?}", start.elapsed());
        for entry in found {
            println!("  {} {:?} {}", entry.word, entry.kind, entry.text);
        }
    }
    Ok(())
}
