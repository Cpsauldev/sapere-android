//! Converts a book to EPUB: `cargo run --example books -- input output.epub`

use std::path::Path;

fn main() {
    let arguments: Vec<_> = std::env::args().skip(1).collect();
    let [input, output] = &arguments[..] else {
        return eprintln!("Usage: books input output.epub");
    };
    let name = Path::new(input).file_name().unwrap_or_default();
    match sapere_core::books::convert(input.as_ref(), &name.to_string_lossy(), output.as_ref()) {
        Ok(true) => println!("Converted"),
        Ok(false) => println!("It's already an EPUB"),
        Err(error) => eprintln!("It couldn't be converted: {error}"),
    }
}
