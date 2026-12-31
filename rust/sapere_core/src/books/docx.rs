//! Word documents.

use std::collections::HashMap;
use std::fs::File;

use roxmltree::{Document, Node};
use zip::ZipArchive;

use super::epub::{Chapter, Epub, LINK, escape, escaped, image_type};
use super::{DEEPEST, Failure, read_text};

struct Reader {
    archive: ZipArchive<File>,
    book: Epub,
    chapter: Chapter,
    /// Where the images and the links are.
    targets: HashMap<String, String>,
    /// The level of the heading that each style is, from 1.
    headings: HashMap<String, usize>,
    /// The name of each image that's already in the book.
    images: HashMap<String, String>,
    notes: Vec<String>,
    is_in_list: bool,
}

fn name<'a>(node: &Node<'a, '_>) -> &'a str {
    node.tag_name().name()
}

fn child<'a, 'i>(node: Node<'a, 'i>, wanted: &str) -> Option<Node<'a, 'i>> {
    node.children().find(|child| name(child) == wanted)
}

/// The attributes have the prefix of Word.
fn attribute<'a>(node: Node<'a, '_>, wanted: &str) -> Option<&'a str> {
    node.attributes()
        .find(|attribute| attribute.name() == wanted)
        .map(|attribute| attribute.value())
}

fn is_on(properties: Option<Node>, wanted: &str) -> bool {
    let Some(node) = properties.and_then(|properties| child(properties, wanted)) else {
        return false;
    };
    !matches!(attribute(node, "val"), Some("0" | "false" | "none" | "off"))
}

impl Reader {
    fn part(&mut self, path: &str) -> Result<Option<String>, Failure> {
        match self.archive.by_name(path) {
            Ok(file) => Ok(Some(
                String::from_utf8_lossy(&read_text(file)?)
                    .trim_start_matches('\u{feff}')
                    .to_owned(),
            )),
            Err(zip::result::ZipError::FileNotFound) => Ok(None),
            Err(error) => Err(error.into()),
        }
    }

    fn read_styles(&mut self) -> Result<(), Failure> {
        let Some(text) = self.part("word/styles.xml")? else {
            return Ok(());
        };
        for style in Document::parse(&text)?
            .root_element()
            .children()
            .filter(|node| name(node) == "style")
        {
            let Some(id) = attribute(style, "styleId") else {
                continue;
            };
            // The name is in English also in other languages
            let title = child(style, "name")
                .and_then(|name| attribute(name, "val"))
                .unwrap_or_default()
                .to_lowercase();
            let level = match title.strip_prefix("heading ") {
                Some(level) => level.parse().ok(),
                None => (title == "title").then_some(1),
            };
            let outline =
                child(style, "pPr").and_then(|properties| child(properties, "outlineLvl"));
            let outline = outline
                .and_then(|level| attribute(level, "val")?.parse::<usize>().ok())
                .filter(|level| *level < 6);
            if let Some(level) = level.or(outline.map(|level| level + 1)) {
                self.headings.insert(id.to_owned(), level.clamp(1, 6));
            }
        }
        Ok(())
    }

    fn finish_chapter(&mut self) {
        self.close_list();
        let chapter = std::mem::take(&mut self.chapter);
        if !chapter.body.is_empty() {
            self.book.chapters.push(chapter);
        }
    }

    fn close_list(&mut self) {
        if std::mem::take(&mut self.is_in_list) {
            self.chapter.body.push_str("</ul>\n");
        }
    }

    fn read_blocks(&mut self, node: Node, depth: usize) {
        if depth > DEEPEST {
            return;
        }
        for block in node.children() {
            match name(&block) {
                "p" => self.read_paragraph(block, depth),
                "tbl" => {
                    self.close_list();
                    self.chapter.body.push_str("<table>");
                    for row in block.children().filter(|node| name(node) == "tr") {
                        self.chapter.body.push_str("<tr>");
                        for cell in row.children().filter(|node| name(node) == "tc") {
                            self.chapter.body.push_str("<td>");
                            self.read_blocks(cell, depth + 1);
                            self.close_list();
                            self.chapter.body.push_str("</td>");
                        }
                        self.chapter.body.push_str("</tr>");
                    }
                    self.chapter.body.push_str("</table>\n");
                }
                "sdt" | "sdtContent" | "ins" | "smartTag" | "customXml" => {
                    self.read_blocks(block, depth + 1)
                }
                _ => {}
            }
        }
    }

    fn read_paragraph(&mut self, paragraph: Node, depth: usize) {
        let properties = child(paragraph, "pPr");
        let style = properties
            .and_then(|properties| child(properties, "pStyle"))
            .and_then(|style| attribute(style, "val"));
        let level = style.and_then(|style| self.headings.get(style).copied());
        let mut content = String::new();
        self.read_runs(paragraph, depth, &mut content);
        if content.trim().is_empty() {
            return;
        }
        if let Some(level) = level {
            let text: String = paragraph
                .descendants()
                .filter(|node| name(node) == "t")
                .filter_map(|node| node.text())
                .collect();
            if level <= 2 && depth == 0 {
                self.finish_chapter();
                self.chapter.title = Some(text.trim().to_owned()).filter(|title| !title.is_empty());
                self.chapter.depth = level - 1;
            }
            self.close_list();
            return self
                .chapter
                .body
                .push_str(&format!("<h{level}>{content}</h{level}>\n"));
        }
        if properties
            .and_then(|properties| child(properties, "numPr"))
            .is_some()
        {
            if !std::mem::replace(&mut self.is_in_list, true) {
                self.chapter.body.push_str("<ul>");
            }
            return self.chapter.body.push_str(&format!("<li>{content}</li>"));
        }
        self.close_list();
        let alignment = properties
            .and_then(|properties| child(properties, "jc"))
            .and_then(|alignment| attribute(alignment, "val"));
        let class = if alignment == Some("center") {
            " class=\"image\""
        } else {
            ""
        };
        self.chapter
            .body
            .push_str(&format!("<p{class}>{content}</p>\n"));
    }

    fn read_runs(&mut self, node: Node, depth: usize, output: &mut String) {
        if depth > DEEPEST {
            return;
        }
        for item in node.children() {
            match name(&item) {
                "r" => self.read_run(item, output),
                "hyperlink" => {
                    let target = attribute(item, "id")
                        .and_then(|id| self.targets.get(id))
                        .filter(|target| target.starts_with("http"));
                    let link = match (target, attribute(item, "anchor")) {
                        (Some(target), _) => format!("<a href=\"{}\">", escaped(target)),
                        (None, Some(anchor)) => format!("<a href=\"{LINK}{}\">", escaped(anchor)),
                        _ => "<a>".into(),
                    };
                    output.push_str(&link);
                    self.read_runs(item, depth + 1, output);
                    output.push_str("</a>");
                }
                "bookmarkStart" => {
                    if let Some(id) = attribute(item, "name").filter(|id| *id != "_GoBack") {
                        output.push_str(&format!("<span id=\"{}\"></span>", escaped(id)));
                    }
                }
                // What was deleted while reviewing isn't there
                "ins" | "smartTag" | "sdt" | "sdtContent" | "customXml" | "fldSimple" => {
                    self.read_runs(item, depth + 1, output)
                }
                _ => {}
            }
        }
    }

    fn read_run(&mut self, run: Node, output: &mut String) {
        let properties = child(run, "rPr");
        if is_on(properties, "vanish") {
            return;
        }
        let mut content = String::new();
        for item in run.children() {
            match name(&item) {
                "t" => escape(item.text().unwrap_or_default(), &mut content),
                "tab" => content.push(' '),
                "br" if attribute(item, "type").is_none() => content.push_str("<br/>"),
                "cr" => content.push_str("<br/>"),
                "noBreakHyphen" => content.push('\u{2011}'),
                "footnoteReference" | "endnoteReference" => {
                    let kind = if name(&item) == "footnoteReference" {
                        "f"
                    } else {
                        "e"
                    };
                    let id = format!(
                        "{kind}{}",
                        escaped(attribute(item, "id").unwrap_or_default())
                    );
                    self.notes.push(id.clone());
                    let number = self.notes.len();
                    content.push_str(&format!(
                        "<sup><a href=\"{LINK}{id}\" epub:type=\"noteref\">{number}</a></sup>"
                    ));
                }
                "drawing" | "pict" => {
                    let image = item.descendants().find_map(|node| match name(&node) {
                        "blip" => attribute(node, "embed"),
                        "imagedata" => attribute(node, "id"),
                        _ => None,
                    });
                    if let Some(image) = image.and_then(|id| self.image(id)) {
                        content.push_str(&format!("<img src=\"images/{image}\" alt=\"\"/>"));
                    }
                }
                _ => {}
            }
        }
        if content.is_empty() {
            return;
        }
        let position = properties
            .and_then(|properties| child(properties, "vertAlign"))
            .and_then(|position| attribute(position, "val"));
        let tags = [
            (is_on(properties, "b"), "strong"),
            (is_on(properties, "i"), "em"),
            (is_on(properties, "u"), "u"),
            (is_on(properties, "strike"), "s"),
            (position == Some("superscript"), "sup"),
            (position == Some("subscript"), "sub"),
        ];
        for (_, tag) in tags.iter().filter(|(is_on, _)| *is_on) {
            output.push_str(&format!("<{tag}>"));
        }
        output.push_str(&content);
        for (_, tag) in tags.iter().rev().filter(|(is_on, _)| *is_on) {
            output.push_str(&format!("</{tag}>"));
        }
    }

    fn image(&mut self, id: &str) -> Option<String> {
        let target = self.targets.get(id)?.clone();
        if let Some(name) = self.images.get(&target) {
            return Some(name.clone());
        }
        let path = target
            .strip_prefix('/')
            .map_or_else(|| format!("word/{target}"), str::to_owned);
        let contents = read_text(self.archive.by_name(&path).ok()?).ok()?;
        image_type(&contents)?;
        let name = self.book.images.len().to_string();
        self.book.images.push((name.clone(), contents));
        self.images.insert(target, name.clone());
        Some(name)
    }

    /// The ones at the foot of the pages, which go at the end.
    fn read_notes(&mut self) -> Result<(), Failure> {
        let used = self.notes.clone();
        let mut found = HashMap::new();
        for (path, kind, tag) in [
            ("word/footnotes.xml", "f", "footnote"),
            ("word/endnotes.xml", "e", "endnote"),
        ] {
            let Some(text) = self.part(path)? else {
                continue;
            };
            for note in Document::parse(&text)?
                .root_element()
                .children()
                .filter(|node| name(node) == tag)
            {
                let id = format!(
                    "{kind}{}",
                    escaped(attribute(note, "id").unwrap_or_default())
                );
                if used.contains(&id) {
                    let mut content = String::new();
                    for paragraph in note.children().filter(|node| name(node) == "p") {
                        content.push_str("<p>");
                        self.read_runs(paragraph, 1, &mut content);
                        content.push_str("</p>");
                    }
                    found.insert(id, content);
                }
            }
        }
        for (index, id) in used.iter().enumerate() {
            if let Some(content) = found.remove(id) {
                let content = content.replacen("<p>", &format!("<p>{}. ", index + 1), 1);
                self.chapter.body.push_str(&format!(
                    "<aside id=\"{id}\" epub:type=\"footnote\">{content}</aside>\n"
                ));
            }
        }
        Ok(())
    }
}

pub fn read(file: File) -> Result<Epub, Failure> {
    let mut reader = Reader {
        archive: ZipArchive::new(file)?,
        book: Epub::default(),
        chapter: Chapter::default(),
        targets: HashMap::new(),
        headings: HashMap::new(),
        images: HashMap::new(),
        notes: Vec::new(),
        is_in_list: false,
    };
    if let Some(text) = reader.part("docProps/core.xml")? {
        let document = Document::parse(&text)?;
        let find = |wanted: &str| {
            let node = document.descendants().find(|node| name(node) == wanted)?;
            node.text().map(str::to_owned)
        };
        reader.book.title = find("title").unwrap_or_default();
        reader.book.author = find("creator").unwrap_or_default();
        reader.book.language = find("language").unwrap_or_default();
    }
    if let Some(text) = reader.part("word/_rels/document.xml.rels")? {
        for relation in Document::parse(&text)?.root_element().children() {
            if let (Some(id), Some(target)) =
                (attribute(relation, "Id"), attribute(relation, "Target"))
            {
                reader.targets.insert(id.to_owned(), target.to_owned());
            }
        }
    }
    reader.read_styles()?;
    let text = reader.part("word/document.xml")?.ok_or(Failure::Unknown)?;
    let document = Document::parse(&text)?;
    let body = child(document.root_element(), "body").ok_or(Failure::Unknown)?;
    reader.read_blocks(body, 0);
    reader.finish_chapter();
    reader.read_notes()?;
    reader.finish_chapter();
    Ok(reader.book)
}
