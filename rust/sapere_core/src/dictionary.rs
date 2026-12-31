//! Dictionaries to look up words without a connection.
//!
//! They're converted once from the formats in which people share them, so that
//! finding a word only reads a few kilobytes of the file, also on a slow
//! electronic ink reader.
//!
//! The file has, in this order:
//!
//! 1. The definitions, in compressed blocks.
//! 2. Every word in alphabetical order with the place of its definition, in
//!    compressed blocks.
//! 3. The first word of each of those blocks, and where every block is.
//! 4. Where the third part starts, and [`MAGIC`].

use std::collections::HashSet;
use std::fs::File;
use std::io::{self, BufRead, BufReader, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::Path;

use flate2::Compression;
use flate2::read::DeflateDecoder;
use flate2::write::DeflateEncoder;

const MAGIC: &[u8; 8] = b"SAPDICT1";
const DEFINITION_BLOCK: usize = 32 * 1024;
const WORDS_IN_BLOCK: usize = 256;

/// More than this is a damaged file.
const MOST_BLOCK: u64 = 16 * 1024 * 1024;
const MOST_WORD: usize = 255;

/// Meanings to return for a word.
const MOST_ENTRIES: usize = 24;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    Plain,
    Html,
    /// It only tells which form of another word it is, and its last word is that one.
    Form,
}

impl Kind {
    fn code(self) -> u8 {
        match self {
            Self::Plain => b'm',
            Self::Html => b'h',
            Self::Form => b'f',
        }
    }

    fn from_code(code: u8) -> Self {
        match code {
            b'h' | b'g' | b'x' => Self::Html,
            b'f' => Self::Form,
            _ => Self::Plain,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Entry {
    pub word: String,
    pub kind: Kind,
    pub text: String,
}

/// The block of a definition, and where it's inside of it.
type Place = (u32, u32);

struct Word {
    start: u32,
    length: u8,
    place: Place,
}

fn damaged() -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, "The dictionary is damaged")
}

/// How words are compared: without capital letters or the spaces around them.
fn key(word: &str) -> String {
    word.trim().to_lowercase()
}

struct Builder<W: Write> {
    output: W,
    position: u64,
    /// Where each block starts. The definitions go first.
    blocks: Vec<u64>,
    definitions: Vec<u8>,
    /// Every word, one after the other, because there can be a million.
    letters: Vec<u8>,
    words: Vec<Word>,
}

impl<W: Write> Builder<W> {
    fn new(output: W) -> Self {
        Self {
            output,
            position: 0,
            blocks: Vec::new(),
            definitions: Vec::new(),
            letters: Vec::new(),
            words: Vec::new(),
        }
    }

    fn write_block(&mut self, contents: &[u8]) -> io::Result<()> {
        let mut encoder = DeflateEncoder::new(Vec::new(), Compression::default());
        encoder.write_all(contents)?;
        let compressed = encoder.finish()?;
        self.output.write_all(&compressed)?;
        self.blocks.push(self.position);
        self.position += compressed.len() as u64;
        Ok(())
    }

    fn define(&mut self, word: &str, kind: Kind, text: &str) -> io::Result<Place> {
        if self.definitions.len() >= DEFINITION_BLOCK {
            let block = std::mem::take(&mut self.definitions);
            self.write_block(&block)?;
        }
        let place = (self.blocks.len() as u32, self.definitions.len() as u32);
        self.definitions.push(kind.code());
        write_text(&mut self.definitions, word);
        write_text(&mut self.definitions, text);
        Ok(place)
    }

    fn add_word(&mut self, word: &str, place: Place) {
        let word = key(word);
        if word.is_empty() || word.len() > MOST_WORD {
            return;
        }
        let start = self.letters.len() as u32;
        self.letters.extend(word.as_bytes());
        self.words.push(Word {
            start,
            length: word.len() as u8,
            place,
        });
    }

    fn finish(mut self) -> io::Result<usize> {
        if self.words.is_empty() {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "There are no words",
            ));
        }
        let block = std::mem::take(&mut self.definitions);
        self.write_block(&block)?;
        let first_words = self.blocks.len();

        let letters = std::mem::take(&mut self.letters);
        let text = |word: &Word| &letters[word.start as usize..][..word.length as usize];
        let mut words = std::mem::take(&mut self.words);
        // Meanings of the same word stay in the order of the dictionary
        words.sort_by(|a, b| text(a).cmp(text(b)));
        words.dedup_by(|a, b| a.place == b.place && text(a) == text(b));

        let mut index = Vec::new();
        for group in words.chunks(WORDS_IN_BLOCK) {
            let mut block = Vec::new();
            let mut previous: &[u8] = &[];
            for word in group {
                let current = text(word);
                let shared = previous
                    .iter()
                    .zip(current)
                    .take_while(|(a, b)| a == b)
                    .count();
                block.push(shared as u8);
                block.push((current.len() - shared) as u8);
                block.extend(&current[shared..]);
                write_number(&mut block, word.place.0.into());
                write_number(&mut block, word.place.1.into());
                previous = current;
            }
            self.write_block(&block)?;
            index.push(text(&group[0]));
        }

        let mut end = Vec::new();
        write_number(&mut end, first_words as u64);
        write_number(&mut end, self.blocks.len() as u64);
        let mut previous = 0;
        for start in self.blocks.iter().chain([&self.position]) {
            write_number(&mut end, start - previous);
            previous = *start;
        }
        for first in index {
            end.push(first.len() as u8);
            end.extend(first);
        }
        self.output.write_all(&end)?;
        self.output.write_all(&self.position.to_le_bytes())?;
        self.output.write_all(MAGIC)?;
        self.output.flush()?;
        Ok(words.len())
    }
}

fn write_number(output: &mut Vec<u8>, mut number: u64) {
    while number >= 0x80 {
        output.push(number as u8 | 0x80);
        number >>= 7;
    }
    output.push(number as u8);
}

fn read_number(input: &mut &[u8]) -> io::Result<u64> {
    let mut number = 0;
    for shift in (0..64).step_by(7) {
        let (&byte, rest) = input.split_first().ok_or_else(damaged)?;
        *input = rest;
        number |= u64::from(byte & 0x7f) << shift;
        if byte < 0x80 {
            return Ok(number);
        }
    }
    Err(damaged())
}

fn write_text(output: &mut Vec<u8>, text: &str) {
    write_number(output, text.len() as u64);
    output.extend(text.as_bytes());
}

fn take<'a>(input: &mut &'a [u8], length: usize) -> io::Result<&'a [u8]> {
    let (taken, rest) = input.split_at_checked(length).ok_or_else(damaged)?;
    *input = rest;
    Ok(taken)
}

fn read_text(input: &mut &[u8]) -> io::Result<String> {
    let length = read_number(input)? as usize;
    Ok(String::from_utf8_lossy(take(input, length)?).into_owned())
}

/// Converts a StarDict dictionary, with its files already uncompressed.
/// `synonyms` is optional. Returns how many words it has.
pub fn convert_stardict(
    info: &str,
    index: &Path,
    synonyms: Option<&Path>,
    definitions: &Path,
    output: &Path,
) -> io::Result<usize> {
    let value = |name: &str| {
        info.lines()
            .find_map(|line| line.split_once('=').filter(|(key, _)| key.trim() == name))
            .map(|(_, value)| value.trim())
    };
    let offset_length = if value("idxoffsetbits") == Some("64") {
        8
    } else {
        4
    };
    let types = value("sametypesequence").unwrap_or("").as_bytes();

    let index = std::fs::read(index)?;
    let mut definitions = File::open(definitions)?;
    let length = definitions.metadata()?.len();
    let mut builder = Builder::new(BufWriter::new(File::create(output)?));

    let mut places = Vec::new();
    let mut rest = index.as_slice();
    let mut read_until = u64::MAX;
    let mut contents = Vec::new();
    while !rest.is_empty() {
        let word = take_word(&mut rest)?;
        let offset = big_endian(take(&mut rest, offset_length)?);
        let size = big_endian(take(&mut rest, 4)?);
        if size > MOST_BLOCK || offset.checked_add(size).is_none_or(|end| end > length) {
            return Err(damaged());
        }
        if read_until != offset {
            definitions.seek(SeekFrom::Start(offset))?;
        }
        contents.resize(size as usize, 0);
        definitions.read_exact(&mut contents)?;
        read_until = offset + size;
        let (kind, text) = stardict_text(&contents, types);
        let place = builder.define(&word, kind, text.trim())?;
        builder.add_word(&word, place);
        places.push(place);
    }
    if let Some(synonyms) = synonyms {
        let synonyms = std::fs::read(synonyms)?;
        let mut rest = synonyms.as_slice();
        while !rest.is_empty() {
            let word = take_word(&mut rest)?;
            let original = big_endian(take(&mut rest, 4)?) as usize;
            builder.add_word(&word, *places.get(original).ok_or_else(damaged)?);
        }
    }
    builder.finish()
}

fn take_word(input: &mut &[u8]) -> io::Result<String> {
    let end = input
        .iter()
        .position(|&byte| byte == 0)
        .ok_or_else(damaged)?;
    let word = String::from_utf8_lossy(take(input, end)?).into_owned();
    take(input, 1)?;
    Ok(word)
}

fn big_endian(bytes: &[u8]) -> u64 {
    bytes
        .iter()
        .fold(0, |number, &byte| number << 8 | u64::from(byte))
}

/// The parts of a definition that can be read. The others are sounds and pictures.
fn stardict_text(mut contents: &[u8], types: &[u8]) -> (Kind, String) {
    let mut kind = Kind::Plain;
    let mut text = String::new();
    let mut position = 0;
    while !contents.is_empty() {
        let is_last = position + 1 == types.len();
        let code = match types.get(position) {
            Some(&code) => code,
            None if types.is_empty() => {
                let code = contents[0];
                contents = &contents[1..];
                code
            }
            None => break,
        };
        position += 1;
        let part = if code.is_ascii_uppercase() {
            // Files start with how long they are, unless they're the last part
            let length = if is_last || contents.len() < 4 {
                contents.len()
            } else {
                let length = big_endian(&contents[..4]) as usize;
                contents = &contents[4..];
                length.min(contents.len())
            };
            contents = &contents[length..];
            continue;
        } else {
            let end = if is_last {
                None
            } else {
                contents.iter().position(|&byte| byte == 0)
            };
            let part = &contents[..end.unwrap_or(contents.len())];
            contents = &contents[end.map_or(contents.len(), |end| end + 1)..];
            part
        };
        if !matches!(
            code,
            b'm' | b'l' | b'g' | b't' | b'x' | b'y' | b'k' | b'w' | b'h' | b'n'
        ) {
            continue;
        }
        if matches!(code, b'h' | b'g' | b'x' | b'k' | b'w') {
            kind = Kind::Html;
        }
        if !text.is_empty() {
            text.push('\n');
        }
        text.push_str(String::from_utf8_lossy(part).trim_end_matches('\0'));
    }
    (kind, text)
}

/// Converts a list with a definition in each line, as JSON with its `word`,
/// `classification`, and `definition`. The ones of a word have to be together.
/// Returns how many words it has.
pub fn convert_list(input: &Path, output: &Path) -> io::Result<usize> {
    let mut builder = Builder::new(BufWriter::new(File::create(output)?));
    let mut current = String::new();
    let mut meanings: Vec<(String, String)> = Vec::new();
    for line in BufReader::new(File::open(input)?).lines() {
        let line = line?;
        if line.trim().is_empty() {
            continue;
        }
        let entry: serde_json::Value = serde_json::from_str(&line)?;
        let text = |name: &str| entry[name].as_str().unwrap_or("").trim().to_owned();
        let word = text("word");
        if word != current {
            add_meanings(&mut builder, &current, &meanings)?;
            meanings.clear();
            current = word;
        }
        meanings.push((text("classification"), text("definition")));
    }
    add_meanings(&mut builder, &current, &meanings)?;
    builder.finish()
}

fn add_meanings<W: Write>(
    builder: &mut Builder<W>,
    word: &str,
    meanings: &[(String, String)],
) -> io::Result<()> {
    let (forms, others): (Vec<_>, Vec<_>) =
        meanings.iter().partition(|(kind, _)| kind == "conjugación");
    let mut html = String::new();
    for group in others.chunk_by(|a, b| a.0 == b.0) {
        html.push_str(&format!("<i>{}</i><ol>", escaped(&group[0].0)));
        for (_, definition) in group {
            html.push_str(&format!("<li>{}</li>", escaped(definition)));
        }
        html.push_str("</ol>");
    }
    if !html.is_empty() {
        let place = builder.define(word, Kind::Html, &html)?;
        builder.add_word(word, place);
    }
    for (_, form) in forms {
        let place = builder.define(word, Kind::Form, form)?;
        builder.add_word(word, place);
    }
    Ok(())
}

fn escaped(text: &str) -> String {
    text.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
}

pub struct Dictionary<R> {
    input: R,
    blocks: Vec<u64>,
    first_words: usize,
    index: Vec<Vec<u8>>,
}

impl Dictionary<File> {
    pub fn open(path: &Path) -> io::Result<Self> {
        Self::new(File::open(path)?)
    }
}

impl<R: Read + Seek> Dictionary<R> {
    pub fn new(mut input: R) -> io::Result<Self> {
        let length = input.seek(SeekFrom::End(0))?;
        let end = length.checked_sub(16).ok_or_else(damaged)?;
        input.seek(SeekFrom::Start(end))?;
        let mut footer = [0; 16];
        input.read_exact(&mut footer)?;
        let start = u64::from_le_bytes(footer[..8].try_into().unwrap_or_default());
        if &footer[8..] != MAGIC || start > end || end - start > MOST_BLOCK {
            return Err(damaged());
        }
        input.seek(SeekFrom::Start(start))?;
        let mut contents = vec![0; (end - start) as usize];
        input.read_exact(&mut contents)?;

        let mut rest = contents.as_slice();
        let first_words = read_number(&mut rest)? as usize;
        let count = read_number(&mut rest)? as usize;
        if first_words > count || count > rest.len() {
            return Err(damaged());
        }
        let mut position = 0u64;
        let blocks = (0..=count)
            .map(|_| {
                position = position
                    .checked_add(read_number(&mut rest)?)
                    .ok_or_else(damaged)?;
                Ok(position)
            })
            .collect::<io::Result<Vec<_>>>()?;
        let index = (first_words..count)
            .map(|_| {
                let length = take(&mut rest, 1)?[0];
                Ok(take(&mut rest, length.into())?.to_vec())
            })
            .collect::<io::Result<Vec<_>>>()?;
        Ok(Self {
            input,
            blocks,
            first_words,
            index,
        })
    }

    fn read_block(&mut self, number: usize) -> io::Result<Vec<u8>> {
        let start = *self.blocks.get(number).ok_or_else(damaged)?;
        let end = *self.blocks.get(number + 1).ok_or_else(damaged)?;
        let length = end
            .checked_sub(start)
            .filter(|&length| length <= MOST_BLOCK)
            .ok_or_else(damaged)?;
        self.input.seek(SeekFrom::Start(start))?;
        let mut compressed = vec![0; length as usize];
        self.input.read_exact(&mut compressed)?;
        let mut contents = Vec::new();
        DeflateDecoder::new(compressed.as_slice())
            .take(2 * MOST_BLOCK)
            .read_to_end(&mut contents)?;
        Ok(contents)
    }

    fn places(&mut self, word: &[u8]) -> io::Result<Vec<Place>> {
        // Its meanings may have started in the block before the first one that starts with it
        let first = self
            .index
            .partition_point(|first| first.as_slice() < word)
            .saturating_sub(1);
        let mut places = Vec::new();
        for number in first..self.index.len() {
            if self.index[number].as_slice() > word {
                break;
            }
            let block = self.read_block(self.first_words + number)?;
            let mut rest = block.as_slice();
            let mut current: Vec<u8> = Vec::new();
            while !rest.is_empty() {
                let lengths = take(&mut rest, 2)?;
                current.truncate(lengths[0].into());
                current.extend(take(&mut rest, lengths[1].into())?);
                let place = (
                    read_number(&mut rest)? as u32,
                    read_number(&mut rest)? as u32,
                );
                if current == word {
                    places.push(place);
                    if places.len() == MOST_ENTRIES {
                        return Ok(places);
                    }
                } else if current.as_slice() > word {
                    return Ok(places);
                }
            }
        }
        Ok(places)
    }

    fn exactly(&mut self, word: &str) -> io::Result<Vec<Entry>> {
        let mut last: Option<(u32, Vec<u8>)> = None;
        let mut entries = Vec::new();
        for (number, start) in self.places(word.as_bytes())? {
            if last.as_ref().is_none_or(|(known, _)| *known != number) {
                last = Some((number, self.read_block(number as usize)?));
            }
            let block = &last.as_ref().ok_or_else(damaged)?.1;
            let mut rest = block.get(start as usize..).ok_or_else(damaged)?;
            entries.push(Entry {
                kind: Kind::from_code(take(&mut rest, 1)?[0]),
                word: read_text(&mut rest)?,
                text: read_text(&mut rest)?,
            });
        }
        Ok(entries)
    }

    /// The meanings of a word as it's written in a book: it can be a plural or
    /// the form of a verb.
    pub fn look_up(&mut self, word: &str) -> io::Result<Vec<Entry>> {
        let word = key(word.trim_matches(|letter: char| !letter.is_alphanumeric()));
        let mut entries = Vec::new();
        for candidate in candidates(&word) {
            entries = self.exactly(&candidate)?;
            if !entries.is_empty() {
                break;
            }
        }
        // What the form of a verb means is in the verb
        let mut known = HashSet::from([word]);
        let originals: Vec<_> = entries
            .iter()
            .filter(|entry| entry.kind == Kind::Form)
            .filter_map(|entry| entry.text.trim_end_matches('.').rsplit(' ').next().map(key))
            .filter(|original| known.insert(original.clone()))
            .collect();
        for original in originals {
            entries.extend(
                self.exactly(&original)?
                    .into_iter()
                    .filter(|entry| entry.kind != Kind::Form),
            );
        }
        Ok(entries)
    }
}

/// The word, and then what it could come from. Many dictionaries only have singulars and infinitives.
fn candidates(word: &str) -> Vec<String> {
    let mut candidates = vec![word.to_owned()];
    // Without the article or the possessive
    for mark in ['’', '\''] {
        if let Some((before, after)) = word.split_once(mark) {
            candidates.push(
                if after.chars().count() <= 1 {
                    before
                } else {
                    after
                }
                .to_owned(),
            );
        }
    }
    #[rustfmt::skip]
    const ENDINGS: [(&str, &str); 18] = [
        ("anes", "án"), ("enes", "én"), ("ines", "ín"), ("ones", "ón"), ("unes", "ún"), ("ces", "z"),
        ("ies", "y"), ("s", ""), ("es", ""), ("ied", "y"), ("ed", ""), ("ed", "e"), ("ing", ""), ("ing", "e"),
        ("x", ""), ("as", "o"), ("a", "o"), ("ly", ""),
    ];
    for (ending, original) in ENDINGS {
        if let Some(stem) = word
            .strip_suffix(ending)
            .filter(|stem| stem.chars().count() >= 2)
        {
            candidates.push(format!("{stem}{original}"));
            // As in "stopped"
            let mut letters = stem.chars().rev();
            if matches!(ending, "ed" | "ing")
                && original.is_empty()
                && letters.next() == letters.next()
            {
                candidates.push(stem.chars().take(stem.chars().count() - 1).collect());
            }
        }
    }
    candidates
}

#[cfg(test)]
mod tests {
    use super::*;

    struct Folder(std::path::PathBuf);

    impl Folder {
        fn new(name: &str) -> Self {
            let folder = std::env::temp_dir().join(format!("sapere-{name}-{}", std::process::id()));
            std::fs::create_dir_all(&folder).unwrap();
            Self(folder)
        }
        fn file(&self, name: &str, contents: &[u8]) -> std::path::PathBuf {
            let file = self.0.join(name);
            std::fs::write(&file, contents).unwrap();
            file
        }
    }

    impl Drop for Folder {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    fn stardict(words: &[(&str, &str)], types: &str) -> (Vec<u8>, Vec<u8>, String) {
        let (mut index, mut definitions) = (Vec::new(), Vec::new());
        for (word, text) in words {
            index.extend(word.as_bytes());
            index.push(0);
            index.extend((definitions.len() as u32).to_be_bytes());
            index.extend((text.len() as u32).to_be_bytes());
            definitions.extend(text.as_bytes());
        }
        (
            index,
            definitions,
            format!("StarDict's dict ifo file\nversion=3.0.0\nsametypesequence={types}\n"),
        )
    }

    #[test]
    fn finds_every_word_of_a_large_dictionary() {
        let folder = Folder::new("large");
        let words: Vec<_> = (0..5000)
            .map(|i| {
                (
                    format!("Palabra{i}"),
                    format!("definición {i} ").repeat(i % 9 + 1),
                )
            })
            .collect();
        let words: Vec<_> = words
            .iter()
            .map(|(word, text)| (word.as_str(), text.as_str()))
            .collect();
        let (index, definitions, info) = stardict(&words, "m");
        let mut synonyms = b"otra\0".to_vec();
        synonyms.extend(4321u32.to_be_bytes());
        let output = folder.0.join("result");
        let count = convert_stardict(
            &info,
            &folder.file("idx", &index),
            Some(&folder.file("syn", &synonyms)),
            &folder.file("dict", &definitions),
            &output,
        )
        .unwrap();
        assert_eq!(count, 5001);
        let mut dictionary = Dictionary::open(&output).unwrap();
        for (word, text) in &words {
            let found = dictionary.look_up(word).unwrap();
            assert_eq!(
                found,
                [Entry {
                    word: (*word).to_owned(),
                    kind: Kind::Plain,
                    text: text.trim().to_owned()
                }]
            );
        }
        assert_eq!(dictionary.look_up("OTRA").unwrap()[0].word, "Palabra4321");
        assert!(dictionary.look_up("nada").unwrap().is_empty());
        assert!(dictionary.look_up("").unwrap().is_empty());
    }

    #[test]
    fn keeps_all_the_meanings_across_blocks() {
        let folder = Folder::new("meanings");
        let words: Vec<_> = (0..WORDS_IN_BLOCK - 3)
            .map(|i| format!("a{i:04}"))
            .collect();
        let mut entries: Vec<_> = words.iter().map(|word| (word.as_str(), "x")).collect();
        let meanings = ["1", "2", "3", "4", "5", "6"];
        entries.extend(meanings.map(|meaning| ("banco", meaning)));
        let (index, definitions, info) = stardict(&entries, "h");
        let output = folder.0.join("result");
        convert_stardict(
            &info,
            &folder.file("idx", &index),
            None,
            &folder.file("dict", &definitions),
            &output,
        )
        .unwrap();
        let found = Dictionary::open(&output).unwrap().look_up("banco").unwrap();
        assert_eq!(
            found
                .iter()
                .map(|entry| entry.text.as_str())
                .collect::<Vec<_>>(),
            meanings
        );
    }

    #[test]
    fn a_form_brings_the_meaning_of_its_verb() {
        let folder = Folder::new("forms");
        let list = r#"{"word":"vivir","classification":"verbo","definition":"Tener vida <aquí>."}
{"word":"vivía","classification":"conjugación","definition":"Primera persona de vivir."}
{"word":"vivía","classification":"conjugación","definition":"Tercera persona de vivir."}
"#;
        let output = folder.0.join("result");
        convert_list(&folder.file("list", list.as_bytes()), &output).unwrap();
        let mut dictionary = Dictionary::open(&output).unwrap();
        let found = dictionary.look_up("«Vivía,").unwrap();
        assert_eq!(
            found
                .iter()
                .map(|entry| entry.word.as_str())
                .collect::<Vec<_>>(),
            ["vivía", "vivía", "vivir"]
        );
        assert_eq!(
            found[2].text,
            "<i>verbo</i><ol><li>Tener vida &lt;aquí&gt;.</li></ol>"
        );
    }

    #[test]
    fn guesses_the_original_word() {
        for (word, original) in [
            ("cities", "city"),
            ("stopped", "stop"),
            ("making", "make"),
            ("rocines", "rocín"),
            ("luces", "luz"),
            ("canciones", "canción"),
            ("l’homme", "homme"),
            ("dog's", "dog"),
            ("blanca", "blanco"),
        ] {
            assert!(
                candidates(word)
                    .iter()
                    .any(|candidate| candidate == original),
                "{word}"
            );
        }
    }

    #[test]
    fn reads_definitions_with_several_parts() {
        assert_eq!(
            stardict_text(b"tpron\0mtext\0", b""),
            (Kind::Plain, "pron\ntext".to_owned())
        );
        assert_eq!(
            stardict_text(b"pron\0<b>text</b>", b"th"),
            (Kind::Html, "pron\n<b>text</b>".to_owned())
        );
        assert_eq!(
            stardict_text(b"W\0\0\0\x02xxmtext\0", b""),
            (Kind::Plain, "text".to_owned())
        );
    }

    #[test]
    fn damaged_files_are_errors() {
        let folder = Folder::new("damaged");
        let (index, definitions, info) = stardict(&[("a", "b"), ("c", "d")], "m");
        let output = folder.0.join("result");
        convert_stardict(
            &info,
            &folder.file("idx", &index),
            None,
            &folder.file("dict", &definitions),
            &output,
        )
        .unwrap();
        let good = std::fs::read(&output).unwrap();
        for length in 0..good.len() {
            assert!(Dictionary::new(io::Cursor::new(&good[..length])).is_err());
        }
        for position in 0..good.len() {
            let mut bad = good.clone();
            bad[position] ^= 0xff;
            // It can still work, but not crash
            if let Ok(mut dictionary) = Dictionary::new(io::Cursor::new(bad)) {
                let _ = dictionary.look_up("a");
            }
        }
        let short = folder.file("short", b"b");
        assert!(
            convert_stardict(&info, &folder.file("idx", &index), None, &short, &output).is_err()
        );
    }
}
