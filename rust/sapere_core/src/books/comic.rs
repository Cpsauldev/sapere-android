//! Comics, which are pictures in a .zip file.

use std::fs::File;
use std::io::{self, Read, Write};
use std::path::Path;

use roxmltree::Document;
use zip::ZipArchive;

use super::epub::{Item, Package, compressed, finish, image_type, page, start, stored};
use super::{Failure, ends_with, names, read_text};

const PICTURES: &[&str] = &[".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp"];

/// What there is at the start of a picture to know its size.
const START: u64 = 256 * 1024;

pub fn is_page(name: &str) -> bool {
    let file = name.rsplit('/').next().unwrap_or(name);
    // macOS leaves copies with a dot
    !file.starts_with('.')
        && !name.starts_with("__MACOSX")
        && PICTURES.iter().any(|extension| ends_with(name, extension))
}

/// So that page 10 comes after page 9.
fn order(name: &str) -> Vec<(u64, String)> {
    let mut parts = Vec::new();
    let mut rest = name;
    while !rest.is_empty() {
        let text_end = rest
            .find(|character: char| character.is_ascii_digit())
            .unwrap_or(rest.len());
        let (text, after) = rest.split_at(text_end);
        let number_end = after
            .find(|character: char| !character.is_ascii_digit())
            .unwrap_or(after.len());
        let (number, after) = after.split_at(number_end);
        parts.push((0, text.to_lowercase()));
        parts.push((number.parse().unwrap_or(u64::MAX), String::new()));
        rest = after;
    }
    parts
}

pub fn convert(file: File, name: &str, output: &Path) -> Result<(), Failure> {
    let mut archive = ZipArchive::new(file)?;
    let mut names = names(&archive);
    names.retain(|name| is_page(name));
    names.sort_by_cached_key(|name| order(name));
    let info = match archive.by_name("ComicInfo.xml") {
        Ok(info) => String::from_utf8_lossy(&read_text(info)?)
            .trim_start_matches('\u{feff}')
            .to_owned(),
        Err(_) => String::new(),
    };
    let info = Document::parse(&info).ok();
    let find = |wanted: &str| {
        let node = info
            .as_ref()?
            .descendants()
            .find(|node| node.tag_name().name() == wanted)?;
        node.text()
            .map(|text| text.trim().to_owned())
            .filter(|text| !text.is_empty())
    };
    let title = match (find("Series"), find("Number"), find("Title")) {
        (Some(series), Some(number), _) => format!("{series} {number}"),
        (Some(series), None, None) => series,
        (_, _, Some(title)) => title,
        _ => name.to_owned(),
    };
    let author = find("Writer").unwrap_or_default();
    let language = find("LanguageISO").unwrap_or_default();
    let is_right_to_left = find("Manga").as_deref() == Some("YesAndRightToLeft");

    let mut book = start(output)?;
    let mut items = Vec::new();
    for name in &names {
        let mut picture = archive.by_name(name)?;
        let mut beginning = Vec::new();
        (&mut picture).take(START).read_to_end(&mut beginning)?;
        let (Some(media_type), Ok(size)) =
            (image_type(&beginning), imagesize::blob_size(&beginning))
        else {
            continue;
        };
        let index = items.len() / 2;
        let href = format!("images/{index}");
        book.start_file(format!("OEBPS/{href}"), stored())?;
        book.write_all(&beginning)?;
        io::copy(&mut picture, &mut book)?;
        items.push(Item {
            id: format!("i{index}"),
            href: href.clone(),
            media_type: media_type.into(),
            is_cover: index == 0,
            is_page: false,
        });

        let (width, height) = (size.width, size.height);
        let head = format!(
            "<meta name=\"viewport\" content=\"width={width}, height={height}\"/>\
             <style>html,body{{margin:0;padding:0}}img{{display:block;width:{width}px;height:{height}px}}</style>"
        );
        let body = format!("<img src=\"{href}\" alt=\"{}\"/>", index + 1);
        book.start_file(format!("OEBPS/p{index}.xhtml"), compressed())?;
        book.write_all(page(&title, &head, &body).as_bytes())?;
        items.push(Item {
            id: format!("p{index}"),
            href: format!("p{index}.xhtml"),
            media_type: "application/xhtml+xml".into(),
            is_cover: false,
            is_page: true,
        });
    }
    if items.is_empty() {
        return Err(Failure::Damaged("it doesn't have any pages".into()));
    }
    let package = Package {
        title: &title,
        author: &author,
        language: &language,
        is_fixed: true,
        is_right_to_left,
        items: &items,
        contents: &[],
    };
    finish(book, &package)
}
