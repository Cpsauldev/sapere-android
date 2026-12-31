//! FictionBook 2.

use std::collections::HashMap;

use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use encoding_rs::Encoding;
use roxmltree::{Document, Node};

use super::epub::{Chapter, Epub, LINK, escape, escaped, image_type};
use super::{DEEPEST, Failure, text};

/// The encoding is written at the start of the file.
fn decode(contents: &[u8]) -> String {
    let start = String::from_utf8_lossy(&contents[..contents.len().min(200)]).into_owned();
    let label = start.split_once("encoding=").map(|(_, rest)| {
        let rest = rest.trim_start_matches(['"', '\'']);
        rest.split(['"', '\'', '?'])
            .next()
            .unwrap_or_default()
            .to_owned()
    });
    match label.and_then(|label| Encoding::for_label(label.as_bytes())) {
        Some(encoding) => encoding.decode(contents).0.into_owned(),
        None => text::decode(contents),
    }
}

fn child<'a, 'i>(node: Node<'a, 'i>, name: &str) -> Option<Node<'a, 'i>> {
    node.children()
        .find(|child| child.tag_name().name() == name)
}

fn text_of(node: Node) -> String {
    let text: String = node
        .descendants()
        .filter(Node::is_text)
        .filter_map(|node| node.text())
        .collect();
    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn link(node: Node) -> Option<String> {
    let link = node
        .attributes()
        .find(|attribute| attribute.name() == "href")?;
    Some(link.value().to_owned())
}

struct Reader {
    book: Epub,
    chapter: Chapter,
    /// The name of each image by its identifier.
    images: HashMap<String, String>,
}

pub fn read(contents: &[u8]) -> Result<Epub, Failure> {
    let text = decode(contents);
    // Some programs leave characters that can't be in XML
    let text: String = text
        .chars()
        .filter(|character| *character >= ' ' || matches!(character, '\n' | '\r' | '\t'))
        .collect();
    let options = roxmltree::ParsingOptions {
        allow_dtd: true,
        ..Default::default()
    };
    let document =
        Document::parse_with_options(text.trim_start_matches('\u{feff}').trim_start(), options)?;
    let root = document.root_element();
    let mut reader = Reader {
        book: Epub::default(),
        chapter: Chapter::default(),
        images: HashMap::new(),
    };
    for binary in root
        .children()
        .filter(|node| node.tag_name().name() == "binary")
    {
        let Some(id) = binary.attribute("id") else {
            continue;
        };
        let data: String = binary
            .text()
            .unwrap_or_default()
            .split_whitespace()
            .collect();
        let Ok(image) = STANDARD.decode(data) else {
            continue;
        };
        if image_type(&image).is_some() {
            let name = reader.book.images.len().to_string();
            reader.images.insert(id.to_owned(), name.clone());
            reader.book.images.push((name, image));
        }
    }
    if let Some(info) =
        child(root, "description").and_then(|description| child(description, "title-info"))
    {
        reader.read_info(info);
    }
    for body in root
        .children()
        .filter(|node| node.tag_name().name() == "body")
    {
        reader.read_section(body, 0);
        reader.finish_chapter();
    }
    Ok(reader.book)
}

impl Reader {
    fn read_info(&mut self, info: Node) {
        self.book.title = child(info, "book-title").map(text_of).unwrap_or_default();
        self.book.language = child(info, "lang").map(text_of).unwrap_or_default();
        let authors = info
            .children()
            .filter(|node| node.tag_name().name() == "author")
            .map(|author| {
                let parts = ["first-name", "middle-name", "last-name"];
                let names: Vec<_> = parts
                    .iter()
                    .filter_map(|part| child(author, part).map(text_of))
                    .filter(|name| !name.is_empty())
                    .collect();
                if names.is_empty() {
                    child(author, "nickname").map(text_of).unwrap_or_default()
                } else {
                    names.join(" ")
                }
            });
        self.book.author = authors
            .filter(|author| !author.is_empty())
            .collect::<Vec<_>>()
            .join(", ");
        let cover = child(info, "coverpage")
            .and_then(|cover| child(cover, "image"))
            .and_then(link);
        self.book.cover = cover.and_then(|id| self.images.get(id.trim_start_matches('#')).cloned());
        if let Some(name) = &self.book.cover {
            self.chapter.body =
                format!("<p class=\"image\"><img src=\"images/{name}\" alt=\"\"/></p>");
            self.finish_chapter();
        }
        if let Some(annotation) = child(info, "annotation") {
            self.read_children(annotation, 0);
            self.finish_chapter();
        }
    }

    fn finish_chapter(&mut self) {
        let chapter = std::mem::take(&mut self.chapter);
        if !chapter.body.trim().is_empty() {
            self.book.chapters.push(chapter);
        }
    }

    /// Each section with a title starts another file.
    fn read_section(&mut self, section: Node, depth: usize) {
        if depth > DEEPEST {
            return;
        }
        let is_note = section.parent().and_then(|parent| parent.attribute("name")) == Some("notes");
        let title = child(section, "title")
            .map(text_of)
            .filter(|title| !title.is_empty());
        if title.is_some() && !is_note {
            self.finish_chapter();
            self.chapter.title = title;
            self.chapter.depth = depth.saturating_sub(1);
        }
        if let Some(id) = section.attribute("id") {
            self.chapter
                .body
                .push_str(&format!("<div id=\"{}\"></div>", escaped(id)));
        }
        for node in section.children() {
            match node.tag_name().name() {
                "section" => self.read_section(node, depth + 1),
                "title" => self.read_title(node, if is_note { 4 } else { (depth + 1).clamp(1, 3) }),
                _ => self.read_node(node, depth),
            }
        }
    }

    fn read_title(&mut self, title: Node, level: usize) {
        self.chapter.body.push_str(&format!("<h{level}>"));
        let lines = title
            .children()
            .filter(|node| node.tag_name().name() == "p");
        for (index, line) in lines.enumerate() {
            if index > 0 {
                self.chapter.body.push_str("<br/>");
            }
            self.read_children(line, 0);
        }
        self.chapter.body.push_str(&format!("</h{level}>\n"));
    }

    fn read_children(&mut self, node: Node, depth: usize) {
        for child in node.children() {
            self.read_node(child, depth + 1);
        }
    }

    fn read_node(&mut self, node: Node, depth: usize) {
        if depth > DEEPEST {
            return;
        }
        if node.is_text() {
            // Between paragraphs there's only space
            let text = node.text().unwrap_or_default();
            return escape(text, &mut self.chapter.body);
        }
        let (start, end) = match node.tag_name().name() {
            "p" => ("<p", "</p>\n"),
            "subtitle" => ("<h4", "</h4>\n"),
            "v" => ("<p class=\"line\"", "</p>\n"),
            "text-author" => ("<p class=\"gap\"", "</p>\n"),
            "emphasis" => ("<em", "</em>"),
            "strong" => ("<strong", "</strong>"),
            "strikethrough" => ("<s", "</s>"),
            "sub" => ("<sub", "</sub>"),
            "sup" => ("<sup", "</sup>"),
            "code" => ("<code", "</code>"),
            "cite" | "epigraph" => ("<blockquote", "</blockquote>\n"),
            "poem" | "stanza" | "annotation" | "date" => ("<div", "</div>\n"),
            "table" => ("<table", "</table>\n"),
            "tr" => ("<tr", "</tr>"),
            "td" => ("<td", "</td>"),
            "th" => ("<th", "</th>"),
            "empty-line" => return self.chapter.body.push_str("<p class=\"gap\">\u{a0}</p>\n"),
            "title" => return self.read_title(node, 4),
            "image" => return self.read_image(node),
            "a" => {
                match link(node) {
                    Some(target) if target.starts_with('#') => {
                        self.chapter
                            .body
                            .push_str(&format!("<a href=\"{LINK}{}\"", escaped(&target[1..])));
                    }
                    Some(target) if target.starts_with("http") => {
                        self.chapter
                            .body
                            .push_str(&format!("<a href=\"{}\"", escaped(&target)));
                    }
                    _ => self.chapter.body.push_str("<a"),
                }
                ("", "</a>")
            }
            _ => return self.read_children(node, depth),
        };
        self.chapter.body.push_str(start);
        if let Some(id) = node.attribute("id") {
            self.chapter
                .body
                .push_str(&format!(" id=\"{}\"", escaped(id)));
        }
        for name in ["colspan", "rowspan"] {
            if let Some(value) = node.attribute(name) {
                self.chapter
                    .body
                    .push_str(&format!(" {name}=\"{}\"", escaped(value)));
            }
        }
        self.chapter.body.push('>');
        self.read_children(node, depth);
        self.chapter.body.push_str(end);
    }

    fn read_image(&mut self, node: Node) {
        let Some(name) = link(node).and_then(|id| self.images.get(id.trim_start_matches('#')))
        else {
            return;
        };
        let image = format!(
            "<img src=\"images/{name}\" alt=\"{}\"/>",
            escaped(node.attribute("alt").unwrap_or_default())
        );
        let is_inline = node.parent().is_some_and(|parent| {
            matches!(parent.tag_name().name(), "p" | "v" | "td" | "th" | "a")
        });
        if is_inline {
            self.chapter.body.push_str(&image);
        } else {
            self.chapter
                .body
                .push_str(&format!("<p class=\"image\">{image}</p>\n"));
        }
    }
}
