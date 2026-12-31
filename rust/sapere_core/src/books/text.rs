//! Plain text and Markdown.

use chardetng::{EncodingDetector, Iso2022JpDetection, Utf8Detection};
use encoding_rs::Encoding;
use pulldown_cmark::{Options, Parser};

use super::epub::{Chapter, Epub, escape};
use super::html;

/// A longer chapter is slow to open on an electronic ink reader.
const LONGEST_CHAPTER: usize = 60_000;
const LONGEST_TITLE: usize = 70;

/// How chapters start, in the languages of the app.
const CHAPTERS: &[&str] = &[
    "chapter",
    "part",
    "book",
    "prologue",
    "epilogue",
    "introduction",
    "preface",
    "capítulo",
    "capitulo",
    "parte",
    "libro",
    "prólogo",
    "epílogo",
    "introducción",
    "capítol",
    "chapitre",
    "partie",
    "livre",
    "kapitel",
    "teil",
    "buch",
    "capitolo",
    "libro",
    "prologo",
    "epilogo",
    "hoofdstuk",
    "deel",
    "rozdział",
    "część",
    "kapitola",
    "část",
    "poglavje",
    "fejezet",
    "bölüm",
    "kısım",
    "chương",
    "phần",
    "bab",
    "bagian",
    "глава",
    "часть",
    "пролог",
    "эпилог",
    "розділ",
    "частина",
    "ĉapitro",
    "atala",
    "kapitulua",
    "الفصل",
    "الباب",
    "فصل",
    "بخش",
    "פרק",
    "บทที่",
    "제",
];

pub fn decode(contents: &[u8]) -> String {
    if let Some((encoding, _)) = Encoding::for_bom(contents) {
        return encoding.decode(contents).0.into_owned();
    }
    let mut detector = EncodingDetector::new(Iso2022JpDetection::Allow);
    detector.feed(contents, true);
    detector
        .guess(None, Utf8Detection::Allow)
        .decode(contents)
        .0
        .into_owned()
}

fn is_title(line: &str) -> bool {
    if line.chars().count() > LONGEST_TITLE || line.ends_with([',', ';']) {
        return false;
    }
    let lower = line.to_lowercase();
    let first = lower
        .split([' ', '.', ':', '\u{a0}'])
        .next()
        .unwrap_or_default();
    let is_east_asian =
        line.starts_with('第') && line.contains(['章', '回', '节', '節', '部', '巻', '卷', '話']);
    CHAPTERS.contains(&first) || is_east_asian
}

pub fn read(text: &str) -> Epub {
    let lines: Vec<_> = text.lines().map(str::trim_end).collect();
    let written = lines.iter().filter(|line| !line.is_empty()).count();
    // Some have a line for each paragraph, and others cut the lines of each one
    let longest = lines
        .iter()
        .map(|line| line.chars().count())
        .max()
        .unwrap_or_default();
    let is_cut = longest <= 100 && written > 20 && lines.len() - written > written / 40;
    let mut paragraphs: Vec<String> = Vec::new();
    let mut is_new = true;
    for line in &lines {
        let line = line.trim();
        if line.is_empty() {
            is_new = true;
            continue;
        }
        match paragraphs.last_mut() {
            Some(last) if is_cut && !is_new && !is_title(line) => {
                last.push(' ');
                last.push_str(line);
            }
            _ => paragraphs.push(line.to_owned()),
        }
        is_new = is_cut && is_title(line);
    }
    let mut book = Epub::default();
    let mut chapter = Chapter::default();
    for paragraph in &paragraphs {
        let is_title = is_title(paragraph);
        if !chapter.body.is_empty() && (is_title || chapter.body.len() > LONGEST_CHAPTER) {
            book.chapters.push(std::mem::take(&mut chapter));
        }
        let tag = if is_title { "h2" } else { "p" };
        chapter.body.push_str(&format!("<{tag}>"));
        escape(paragraph, &mut chapter.body);
        chapter.body.push_str(&format!("</{tag}>\n"));
        if is_title {
            chapter.title = Some(paragraph.clone());
        }
    }
    book.chapters.push(chapter);
    book
}

pub fn read_markdown(text: &str) -> Epub {
    let options =
        Options::ENABLE_TABLES | Options::ENABLE_STRIKETHROUGH | Options::ENABLE_FOOTNOTES;
    let mut output = String::new();
    pulldown_cmark::html::push_html(&mut output, Parser::new_ext(text, options));
    html::read(&output)
}
