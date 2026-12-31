//! A web page.

use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use html5ever::tendril::TendrilSink;
use html5ever::{ParseOpts, parse_document};
use markup5ever_rcdom::{Handle, NodeData, RcDom};

use super::DEEPEST;
use super::epub::{Chapter, Epub, LINK, escape, image_type};

/// The ones that are only for the text and the images. The contents of the other ones stay.
const KEPT: &[&str] = &[
    "a",
    "abbr",
    "article",
    "aside",
    "b",
    "bdi",
    "bdo",
    "big",
    "blockquote",
    "br",
    "caption",
    "cite",
    "code",
    "dd",
    "del",
    "dfn",
    "div",
    "dl",
    "dt",
    "em",
    "figcaption",
    "figure",
    "h1",
    "h2",
    "h3",
    "h4",
    "h5",
    "h6",
    "hr",
    "i",
    "img",
    "ins",
    "kbd",
    "li",
    "mark",
    "ol",
    "p",
    "pre",
    "q",
    "rp",
    "rt",
    "ruby",
    "s",
    "samp",
    "section",
    "small",
    "span",
    "strong",
    "sub",
    "sup",
    "table",
    "tbody",
    "td",
    "tfoot",
    "th",
    "thead",
    "tr",
    "u",
    "ul",
    "var",
];
const LEFT_OUT: &[&str] = &[
    "script", "style", "noscript", "template", "iframe", "object", "embed", "form", "button",
    "input", "select", "textarea", "svg", "math", "video", "audio", "canvas", "head", "nav",
];
/// Longer than this, it's cut before the next paragraph.
const LONGEST_CHAPTER: usize = 150_000;

#[derive(Default)]
struct Reader {
    book: Epub,
    chapter: Chapter,
    /// The tags that are open, to close them at the end of a chapter.
    open: Vec<&'static str>,
}

fn attribute(node: &Handle, name: &str) -> Option<String> {
    let NodeData::Element { attrs, .. } = &node.data else {
        return None;
    };
    let attributes = attrs.borrow();
    let found = attributes
        .iter()
        .find(|attribute| &*attribute.name.local == name)?;
    Some(found.value.to_string())
}

fn name(node: &Handle) -> Option<String> {
    match &node.data {
        NodeData::Element { name, .. } => Some(name.local.to_string()),
        _ => None,
    }
}

fn text_of(node: &Handle, depth: usize, output: &mut String) {
    if let NodeData::Text { contents } = &node.data {
        output.push_str(&contents.borrow());
    }
    if depth < DEEPEST {
        for child in node.children.borrow().iter() {
            text_of(child, depth + 1, output);
        }
    }
}

fn clean_text(node: &Handle) -> String {
    let mut text = String::new();
    text_of(node, 0, &mut text);
    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

impl Reader {
    /// Starts another file. It's only done where nothing but groups is open.
    fn cut(&mut self) {
        for tag in self.open.iter().rev() {
            self.chapter.body.push_str(&format!("</{tag}>"));
        }
        let is_empty = !self.chapter.body.contains("<p")
            && self.chapter.title.is_none()
            && !self.chapter.body.contains("<img")
            && self.chapter.body.split('<').all(|part| {
                part.split_once('>')
                    .is_none_or(|(_, text)| text.trim().is_empty())
            });
        let done = std::mem::take(&mut self.chapter);
        if !is_empty {
            self.book.chapters.push(done);
        }
        for tag in &self.open {
            self.chapter.body.push_str(&format!("<{tag}>"));
        }
    }

    fn read(&mut self, node: &Handle, depth: usize) {
        if depth > DEEPEST {
            return;
        }
        match &node.data {
            NodeData::Text { contents } => {
                return escape(&contents.borrow(), &mut self.chapter.body);
            }
            NodeData::Comment { .. }
            | NodeData::ProcessingInstruction { .. }
            | NodeData::Doctype { .. } => return,
            _ => {}
        }
        let tag = name(node).unwrap_or_default();
        if tag == "head" {
            return self.read_head(node);
        }
        if LEFT_OUT.contains(&&*tag) {
            return;
        }
        let kept = KEPT.iter().find(|kept| **kept == tag).copied();
        let can_cut = self
            .open
            .iter()
            .all(|tag| matches!(*tag, "div" | "section" | "article"));
        if can_cut
            && let Some(level @ (b'1' | b'2')) =
                tag.strip_prefix('h').and_then(|level| level.bytes().next())
        {
            let title = clean_text(node);
            if !title.is_empty() {
                self.cut();
                self.chapter.title = Some(title);
                self.chapter.depth = usize::from(level == b'2');
            }
        } else if can_cut && tag == "p" && self.chapter.body.len() > LONGEST_CHAPTER {
            self.cut();
        }
        let Some(kept) = kept else {
            return self.read_children(node, depth);
        };
        if kept == "img" {
            return self.read_image(node);
        }
        self.chapter.body.push_str(&format!("<{kept}"));
        let id = attribute(node, "id").or_else(|| attribute(node, "name").filter(|_| kept == "a"));
        if let Some(id) = id.filter(|id| !id.is_empty() && !id.contains(char::is_whitespace)) {
            self.push_attribute("id", &id);
        }
        for allowed in ["colspan", "rowspan", "start", "dir", "lang", "title"] {
            if let Some(value) = attribute(node, allowed) {
                self.push_attribute(allowed, &value);
            }
        }
        if kept == "a"
            && let Some(target) = attribute(node, "href")
        {
            if let Some(id) = target.strip_prefix('#') {
                self.chapter.body.push_str(&format!(" href=\"{LINK}"));
                escape(id, &mut self.chapter.body);
                self.chapter.body.push('"');
            } else if target.starts_with("http://") || target.starts_with("https://") {
                self.push_attribute("href", &target);
            }
        }
        if matches!(kept, "br" | "hr") {
            return self.chapter.body.push_str("/>");
        }
        self.chapter.body.push('>');
        self.open.push(kept);
        self.read_children(node, depth);
        self.open.pop();
        self.chapter.body.push_str(&format!("</{kept}>"));
    }

    fn push_attribute(&mut self, name: &str, value: &str) {
        self.chapter.body.push_str(&format!(" {name}=\""));
        escape(value, &mut self.chapter.body);
        self.chapter.body.push('"');
    }

    fn read_children(&mut self, node: &Handle, depth: usize) {
        for child in node.children.borrow().iter() {
            self.read(child, depth + 1);
        }
    }

    fn read_head(&mut self, head: &Handle) {
        for child in head.children.borrow().iter() {
            match name(child).as_deref() {
                Some("title") => self.book.title = clean_text(child),
                Some("meta")
                    if attribute(child, "name")
                        .is_some_and(|name| name.eq_ignore_ascii_case("author")) =>
                {
                    self.book.author = attribute(child, "content").unwrap_or_default();
                }
                _ => {}
            }
        }
    }

    /// Only the ones that are inside of the page, because the other files aren't here.
    fn read_image(&mut self, node: &Handle) {
        let source = attribute(node, "src").unwrap_or_default();
        let contents = source
            .strip_prefix("data:")
            .and_then(|data| data.split_once(";base64,"))
            .and_then(|(_, data)| {
                STANDARD
                    .decode(data.split_whitespace().collect::<String>())
                    .ok()
            });
        let description = attribute(node, "alt").unwrap_or_default();
        let Some(contents) = contents.filter(|contents| image_type(contents).is_some()) else {
            return escape(&description, &mut self.chapter.body);
        };
        let name = format!("{}", self.book.images.len());
        self.chapter
            .body
            .push_str(&format!("<img src=\"images/{name}\""));
        self.push_attribute("alt", &description);
        self.chapter.body.push_str("/>");
        self.book.images.push((name, contents));
    }
}

pub fn read(text: &str) -> Epub {
    let document = parse_document(RcDom::default(), ParseOpts::default()).one(text);
    let mut reader = Reader::default();
    for child in document.document.children.borrow().iter() {
        if let Some(language) = attribute(child, "lang") {
            reader.book.language = language;
        }
        reader.read(child, 0);
    }
    reader.cut();
    reader.book
}
