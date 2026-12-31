//! Turns books in other formats into EPUB, so that all of them are read, highlighted
//! and searched in the same way.

mod comic;
mod docx;
mod epub;
mod fb2;
mod html;
mod text;

use std::fmt;
use std::fs::File;
use std::io::{self, Read, Seek, SeekFrom};
use std::path::Path;

use zip::ZipArchive;

/// More than this isn't a text.
const MOST_TEXT: u64 = 128 * 1024 * 1024;

/// Elements inside of others. The rest is left out, because it isn't a book.
const DEEPEST: usize = 200;

#[derive(Debug)]
pub enum Failure {
    /// Only the app of its store can open it.
    Protected,
    /// It isn't a book, or it isn't in a known format.
    Unknown,
    Damaged(String),
    Io(io::Error),
}

impl fmt::Display for Failure {
    fn fmt(&self, formatter: &mut fmt::Formatter) -> fmt::Result {
        match self {
            Self::Protected => write!(formatter, "the book has copy protection"),
            Self::Unknown => write!(formatter, "unknown format"),
            Self::Damaged(reason) => write!(formatter, "the book is damaged: {reason}"),
            Self::Io(error) => error.fmt(formatter),
        }
    }
}

impl std::error::Error for Failure {}

impl From<io::Error> for Failure {
    fn from(error: io::Error) -> Self {
        Self::Io(error)
    }
}

impl From<zip::result::ZipError> for Failure {
    fn from(error: zip::result::ZipError) -> Self {
        Self::Damaged(error.to_string())
    }
}

impl From<roxmltree::Error> for Failure {
    fn from(error: roxmltree::Error) -> Self {
        Self::Damaged(error.to_string())
    }
}

impl From<boko::Error> for Failure {
    fn from(error: boko::Error) -> Self {
        match error {
            boko::Error::DrmProtected(_) => Self::Protected,
            boko::Error::Io(error) => Self::Io(error),
            other => Self::Damaged(other.to_string()),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Format {
    /// It doesn't have to be converted.
    Epub,
    Kindle(boko::Format),
    FictionBook,
    /// The same one inside of a .zip file.
    ZippedFictionBook,
    Comic,
    Docx,
    Html,
    Markdown,
    Text,
}

/// `name` is only needed for the ones that are plain text.
pub fn recognize(file: &mut File, name: &str) -> Result<Format, Failure> {
    let mut start = Vec::new();
    file.seek(SeekFrom::Start(0))?;
    file.take(4096).read_to_end(&mut start)?;
    file.seek(SeekFrom::Start(0))?;
    let extension = name.rsplit_once('.').map(|(_, end)| end.to_lowercase());
    let extension = extension.as_deref().unwrap_or_default();
    if start.starts_with(b"\xeaDRMION\xee") {
        return Err(Failure::Protected);
    }
    if start.starts_with(b"CONT") {
        return Ok(Format::Kindle(boko::Format::Kfx));
    }
    if let Some(b"BOOKMOBI" | b"TEXtREAd") = start.get(60..68) {
        return recognize_kindle(file);
    }
    if start.starts_with(b"PK") {
        let archive = ZipArchive::new(&mut *file)?;
        let has = |name: &str| archive.index_for_name(name).is_some();
        if has("META-INF/container.xml") {
            return Ok(Format::Epub);
        }
        if has("word/document.xml") {
            return Ok(Format::Docx);
        }
        if names(&archive).iter().any(|name| ends_with(name, ".fb2")) {
            return Ok(Format::ZippedFictionBook);
        }
        if names(&archive).iter().any(|name| comic::is_page(name)) {
            return Ok(Format::Comic);
        }
        return Err(Failure::Unknown);
    }
    let text = text::decode(&start).to_lowercase();
    if text.contains("<fictionbook") {
        return Ok(Format::FictionBook);
    }
    match extension {
        "html" | "htm" | "xhtml" | "xht" => return Ok(Format::Html),
        "md" | "markdown" => return Ok(Format::Markdown),
        "fb2" => return Ok(Format::FictionBook),
        _ => {}
    }
    let first = text.trim_start_matches('\u{feff}').trim_start();
    if first.starts_with("<!doctype html") || first.starts_with("<html") {
        return Ok(Format::Html);
    }
    let is_binary = start
        .iter()
        .any(|byte| *byte < b' ' && !matches!(byte, b'\t' | b'\n' | b'\r' | 0x0c | 0x1a | 0x1b));
    let is_wide = start.starts_with(&[0xff, 0xfe]) || start.starts_with(&[0xfe, 0xff]);
    if start.is_empty() || (is_binary && !is_wide) {
        return Err(Failure::Unknown);
    }
    Ok(Format::Text)
}

/// The older ones have the text in another way.
fn recognize_kindle(file: &mut File) -> Result<Format, Failure> {
    let mut offset = [0; 4];
    file.seek(SeekFrom::Start(78))?;
    file.read_exact(&mut offset)?;
    let mut header = [0; 40];
    file.seek(SeekFrom::Start(u32::from_be_bytes(offset).into()))?;
    file.read_exact(&mut header)?;
    file.seek(SeekFrom::Start(0))?;
    if header[12..14] != [0, 0] {
        return Err(Failure::Protected);
    }
    let version = u32::from_be_bytes([header[36], header[37], header[38], header[39]]);
    let is_new = header[16..20] == *b"MOBI" && version == 8;
    Ok(Format::Kindle(if is_new {
        boko::Format::Azw3
    } else {
        boko::Format::Mobi
    }))
}

fn names(archive: &ZipArchive<impl Read + Seek>) -> Vec<String> {
    let names = archive.file_names().filter_map(Result::ok);
    names.map(|name| name.into_owned()).collect()
}

fn ends_with(name: &str, extension: &str) -> bool {
    name.len() >= extension.len()
        && name.is_char_boundary(name.len() - extension.len())
        && name[name.len() - extension.len()..].eq_ignore_ascii_case(extension)
}

/// Writes the book as an EPUB. `name` is the one of the file, which is the title if
/// the book doesn't have one. Returns false if it was already one, and then nothing
/// is written.
pub fn convert(input: &Path, name: &str, output: &Path) -> Result<bool, Failure> {
    let mut file = File::open(input)?;
    let format = recognize(&mut file, name)?;
    let title = name.rsplit_once('.').map_or(name, |(start, _)| start);
    let book = match format {
        Format::Epub => return Ok(false),
        Format::Kindle(format) => {
            convert_kindle(input, format, output)?;
            return Ok(true);
        }
        Format::Comic => {
            comic::convert(file, title, output)?;
            return Ok(true);
        }
        Format::FictionBook => fb2::read(&read_text(file)?)?,
        Format::ZippedFictionBook => {
            let mut archive = ZipArchive::new(file)?;
            let name = names(&archive)
                .into_iter()
                .find(|name| ends_with(name, ".fb2"));
            let name = name.ok_or(Failure::Unknown)?;
            fb2::read(&read_text(archive.by_name(&name)?)?)?
        }
        Format::Docx => docx::read(file)?,
        Format::Html => html::read(&text::decode(&read_text(file)?)),
        Format::Markdown => text::read_markdown(&text::decode(&read_text(file)?)),
        Format::Text => text::read(&text::decode(&read_text(file)?)),
    };
    book.write(title, output)?;
    Ok(true)
}

fn read_text(input: impl Read) -> Result<Vec<u8>, Failure> {
    let mut contents = Vec::new();
    input.take(MOST_TEXT + 1).read_to_end(&mut contents)?;
    if contents.len() as u64 > MOST_TEXT {
        return Err(Failure::Damaged("it's too large".into()));
    }
    Ok(contents)
}

fn convert_kindle(input: &Path, format: boko::Format, output: &Path) -> Result<(), Failure> {
    // Damaged files shouldn't close the app
    let result = std::panic::catch_unwind(|| -> Result<(), Failure> {
        let book = boko::Book::open_format(input, format)?;
        let mut file = io::BufWriter::new(File::create(output)?);
        book.export(boko::Format::Epub, &mut file)?;
        io::Write::flush(&mut file)?;
        Ok(())
    });
    result.unwrap_or_else(|_| Err(Failure::Damaged("it can't be read".into())))
}

#[cfg(test)]
mod tests;
