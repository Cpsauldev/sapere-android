//! Writes an EPUB 3.

use std::collections::HashMap;
use std::fmt::Write as _;
use std::fs::File;
use std::io::{BufWriter, Seek, Write};
use std::path::Path;

use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipWriter};

use super::Failure;

const CONTAINER: &str = r#"<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"#;

const STYLE: &str = "\
p{margin:0;text-indent:1.2em}
h1,h2,h3,h4,h5,h6{text-indent:0;margin:1.4em 0 .8em;line-height:1.25}
h1+p,h2+p,h3+p,h4+p,p.first,p.line,li p,td p,p.gap{text-indent:0}
p.gap{margin-top:1em}
p.line{margin-left:1.5em}
blockquote{margin:1em 1.5em}
pre{white-space:pre-wrap}
img{max-width:100%;height:auto}
figure,p.image{margin:1em 0;text-align:center;text-indent:0}
table{border-collapse:collapse;margin:1em 0}
td,th{border:1px solid currentColor;padding:.3em .5em;vertical-align:top}
";

/// Marks a link to something whose file isn't known until the end.
pub const LINK: char = '\u{e000}';

#[derive(Default)]
pub struct Chapter {
    /// It isn't in the table of contents without one.
    pub title: Option<String>,
    /// How many chapters it's inside of.
    pub depth: usize,
    /// XHTML.
    pub body: String,
}

#[derive(Default)]
pub struct Epub {
    pub title: String,
    pub author: String,
    /// Such as `es`, or empty.
    pub language: String,
    /// One of `images`.
    pub cover: Option<String>,
    pub chapters: Vec<Chapter>,
    /// By the name that the chapters use, inside of `images/`.
    pub images: Vec<(String, Vec<u8>)>,
}

pub fn escape(text: &str, output: &mut String) {
    for character in text.chars() {
        match character {
            '&' => output.push_str("&amp;"),
            '<' => output.push_str("&lt;"),
            '>' => output.push_str("&gt;"),
            '"' => output.push_str("&quot;"),
            // They can't be in XML
            '\0'..='\u{8}'
            | '\u{b}'
            | '\u{c}'
            | '\u{e}'..='\u{1f}'
            | '\u{fffe}'
            | '\u{ffff}'
            | LINK => {}
            other => output.push(other),
        }
    }
}

pub fn escaped(text: &str) -> String {
    let mut output = String::with_capacity(text.len());
    escape(text, &mut output);
    output
}

pub fn image_type(contents: &[u8]) -> Option<&'static str> {
    use imagesize::ImageType;
    match imagesize::image_type(contents) {
        Ok(ImageType::Png) => Some("image/png"),
        Ok(ImageType::Jpeg) => Some("image/jpeg"),
        Ok(ImageType::Gif) => Some("image/gif"),
        Ok(ImageType::Webp) => Some("image/webp"),
        Ok(ImageType::Bmp) => Some("image/bmp"),
        _ => None,
    }
}

pub struct Item {
    pub id: String,
    pub href: String,
    pub media_type: String,
    pub is_cover: bool,
    /// It's one of the pages, in their order.
    pub is_page: bool,
}

/// The files that don't depend on what the book has.
pub struct Package<'a> {
    pub title: &'a str,
    pub author: &'a str,
    pub language: &'a str,
    pub is_fixed: bool,
    pub is_right_to_left: bool,
    pub items: &'a [Item],
    /// The title, depth, and place of each chapter.
    pub contents: &'a [(String, usize, String)],
}

pub fn stored() -> SimpleFileOptions {
    SimpleFileOptions::default().compression_method(CompressionMethod::Stored)
}

pub fn compressed() -> SimpleFileOptions {
    SimpleFileOptions::default().compression_method(CompressionMethod::Deflated)
}

pub fn start(output: &Path) -> Result<ZipWriter<BufWriter<File>>, Failure> {
    let mut archive = ZipWriter::new(BufWriter::new(File::create(output)?));
    archive.start_file("mimetype", stored())?;
    archive.write_all(b"application/epub+zip")?;
    archive.start_file("META-INF/container.xml", compressed())?;
    archive.write_all(CONTAINER.as_bytes())?;
    Ok(archive)
}

pub fn page(title: &str, head: &str, body: &str) -> String {
    format!(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE html>\n<html xmlns=\"http://www.w3.org/1999/xhtml\" \
         xmlns:epub=\"http://www.idpf.org/2007/ops\"><head><meta charset=\"UTF-8\"/><title>{}</title>{head}</head>\
         <body>{body}</body></html>",
        escaped(title)
    )
}

/// Writes the last files and closes the archive.
pub fn finish<W: Write + Seek>(
    mut archive: ZipWriter<W>,
    package: &Package,
) -> Result<(), Failure> {
    let mut manifest = String::new();
    let mut spine = String::new();
    for item in package.items {
        let properties = if item.is_cover {
            " properties=\"cover-image\""
        } else {
            ""
        };
        let _ = write!(
            manifest,
            "<item id=\"{}\" href=\"{}\" media-type=\"{}\"{properties}/>",
            item.id, item.href, item.media_type
        );
        if item.is_page {
            let _ = write!(spine, "<itemref idref=\"{}\"/>", item.id);
        }
    }
    let author = if package.author.is_empty() {
        String::new()
    } else {
        format!("<dc:creator>{}</dc:creator>", escaped(package.author))
    };
    let layout = if package.is_fixed {
        "<meta property=\"rendition:layout\">pre-paginated</meta>"
    } else {
        ""
    };
    let direction = if package.is_right_to_left {
        " page-progression-direction=\"rtl\""
    } else {
        ""
    };
    let language = if package.language.is_empty() {
        "und"
    } else {
        package.language
    };
    archive.start_file("OEBPS/content.opf", compressed())?;
    write!(
        archive,
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" \
         unique-identifier=\"id\"><metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\
         <dc:identifier id=\"id\">sapere</dc:identifier><dc:title>{}</dc:title>{author}<dc:language>{}</dc:language>\
         <meta property=\"dcterms:modified\">2000-01-01T00:00:00Z</meta>{layout}</metadata>\
         <manifest><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>{manifest}</manifest>\
         <spine{direction}>{spine}</spine></package>",
        escaped(package.title),
        escaped(language),
    )?;
    archive.start_file("OEBPS/nav.xhtml", compressed())?;
    archive.write_all(contents_page(package).as_bytes())?;
    archive.finish()?.flush()?;
    Ok(())
}

fn contents_page(package: &Package) -> String {
    let mut body = String::from("<nav epub:type=\"toc\"><ol>");
    let mut depth = 0;
    let first = package.items.iter().find(|item| item.is_page);
    let whole = first.map(|item| (package.title.to_owned(), 0, item.href.clone()));
    let entries = if package.contents.is_empty() {
        whole.as_slice()
    } else {
        package.contents
    };
    for (index, (title, wanted, href)) in entries.iter().enumerate() {
        // Only one more than the one before
        let wanted = if index == 0 {
            0
        } else {
            (*wanted).min(depth + 1)
        };
        if index > 0 {
            if wanted > depth {
                body.push_str("<ol>");
            } else {
                body.push_str("</li>");
                body.push_str(&"</ol></li>".repeat(depth - wanted));
            }
        }
        depth = wanted;
        let _ = write!(body, "<li><a href=\"{href}\">{}</a>", escaped(title));
    }
    if !entries.is_empty() {
        body.push_str("</li>");
        body.push_str(&"</ol></li>".repeat(depth));
    }
    body.push_str("</ol></nav>");
    page(package.title, "", &body)
}

impl Epub {
    /// The place of each `id` of the text.
    fn places(&self) -> HashMap<&str, usize> {
        let mut places = HashMap::new();
        for (index, chapter) in self.chapters.iter().enumerate() {
            for part in chapter.body.split(" id=\"").skip(1) {
                if let Some((id, _)) = part.split_once('"') {
                    places.entry(id).or_insert(index);
                }
            }
        }
        places
    }

    /// `name` is the title if the book doesn't have one.
    pub fn write(&self, name: &str, output: &Path) -> Result<(), Failure> {
        if self.chapters.iter().all(|chapter| chapter.body.is_empty()) {
            return Err(Failure::Damaged("it doesn't have any text".into()));
        }
        let title = if self.title.trim().is_empty() {
            name
        } else {
            self.title.trim()
        };
        let places = self.places();
        let mut archive = start(output)?;
        archive.start_file("OEBPS/style.css", compressed())?;
        archive.write_all(STYLE.as_bytes())?;
        let mut items = vec![Item {
            id: "style".into(),
            href: "style.css".into(),
            media_type: "text/css".into(),
            is_cover: false,
            is_page: false,
        }];
        let mut contents = Vec::new();
        for (index, chapter) in self.chapters.iter().enumerate() {
            let href = format!("c{index}.xhtml");
            archive.start_file(format!("OEBPS/{href}"), compressed())?;
            let head = "<link rel=\"stylesheet\" href=\"style.css\"/>";
            let body = resolve_links(&chapter.body, &places);
            archive.write_all(
                page(chapter.title.as_deref().unwrap_or(title), head, &body).as_bytes(),
            )?;
            if let Some(title) = &chapter.title {
                contents.push((title.clone(), chapter.depth, href.clone()));
            }
            items.push(Item {
                id: format!("c{index}"),
                href,
                media_type: "application/xhtml+xml".into(),
                is_cover: false,
                is_page: true,
            });
        }
        for (index, (name, image)) in self.images.iter().enumerate() {
            let Some(media_type) = image_type(image) else {
                continue;
            };
            archive.start_file(format!("OEBPS/images/{name}"), stored())?;
            archive.write_all(image)?;
            items.push(Item {
                id: format!("i{index}"),
                href: format!("images/{name}"),
                media_type: media_type.into(),
                is_cover: self.cover.as_ref() == Some(name),
                is_page: false,
            });
        }
        let package = Package {
            title,
            author: self.author.trim(),
            language: self.language.trim(),
            is_fixed: false,
            is_right_to_left: false,
            items: &items,
            contents: &contents,
        };
        finish(archive, &package)
    }
}

/// Puts the file before each link to a place in the book.
fn resolve_links(body: &str, places: &HashMap<&str, usize>) -> String {
    let mut parts = body.split(LINK);
    let mut output = parts.next().unwrap_or_default().to_owned();
    for part in parts {
        let id = part.split('"').next().unwrap_or_default();
        match places.get(id) {
            Some(index) => {
                let _ = write!(output, "c{index}.xhtml#");
            }
            None => output.push('#'),
        }
        output.push_str(part);
    }
    output
}
