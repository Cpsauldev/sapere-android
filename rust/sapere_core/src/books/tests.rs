use std::io::{Cursor, Write};
use std::path::PathBuf;

use zip::write::SimpleFileOptions;
use zip::{ZipArchive, ZipWriter};

use super::*;

const PIXEL: &str = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

fn pixel() -> Vec<u8> {
    use base64::Engine;
    base64::engine::general_purpose::STANDARD
        .decode(PIXEL)
        .unwrap()
}

fn zipped(files: &[(&str, &[u8])]) -> Vec<u8> {
    let mut archive = ZipWriter::new(Cursor::new(Vec::new()));
    for (name, contents) in files {
        archive
            .start_file(*name, SimpleFileOptions::default())
            .unwrap();
        archive.write_all(contents).unwrap();
    }
    archive.finish().unwrap().into_inner()
}

fn temporary(name: &str) -> PathBuf {
    let folder = std::env::temp_dir().join(format!("sapere-books-{}", std::process::id()));
    std::fs::create_dir_all(&folder).unwrap();
    folder.join(name)
}

struct Converted(ZipArchive<File>);

impl Converted {
    fn read(&mut self, name: &str) -> String {
        let mut text = String::new();
        self.0
            .by_name(&format!("OEBPS/{name}"))
            .unwrap()
            .read_to_string(&mut text)
            .unwrap();
        text
    }
}

fn converted(name: &str, contents: &[u8]) -> Converted {
    let input = temporary(name);
    let output = temporary(&format!("{name}.epub"));
    std::fs::write(&input, contents).unwrap();
    assert!(convert(&input, name, &output).unwrap());
    let mut archive = ZipArchive::new(File::open(&output).unwrap()).unwrap();
    // The reader needs each file to be correct XML
    for index in 0..archive.len() {
        let mut file = archive.by_index(index).unwrap();
        let name = file.name().unwrap().into_owned();
        if [".xhtml", ".opf", ".xml"]
            .iter()
            .any(|extension| ends_with(&name, extension))
        {
            let mut text = String::new();
            file.read_to_string(&mut text).unwrap();
            let options = roxmltree::ParsingOptions {
                allow_dtd: true,
                ..Default::default()
            };
            Document::parse_with_options(&text, options)
                .unwrap_or_else(|error| panic!("{}: {error}\n{text}", name));
        }
    }
    Converted(archive)
}

use roxmltree::Document;

fn failure(name: &str, contents: &[u8]) -> Failure {
    let input = temporary(name);
    std::fs::write(&input, contents).unwrap();
    convert(&input, name, &temporary(&format!("{name}.epub"))).unwrap_err()
}

#[test]
fn text_has_its_chapters() {
    let mut book = converted(
        "El viaje.txt",
        "Capítulo 1\n\nUna línea & otra.\n\nCapítulo 2\n\nFin <aquí>.\n".as_bytes(),
    );
    assert!(
        book.read("content.opf")
            .contains("<dc:title>El viaje</dc:title>")
    );
    assert!(
        book.read("c0.xhtml")
            .contains("<h2>Capítulo 1</h2>\n<p>Una línea &amp; otra.</p>")
    );
    assert!(book.read("c1.xhtml").contains("Fin &lt;aquí&gt;."));
    let contents = book.read("nav.xhtml");
    assert!(contents.contains("<a href=\"c1.xhtml\">Capítulo 2</a>"));
}

#[test]
fn text_joins_the_lines_that_were_cut() {
    let paragraph = "Una frase que sigue en la línea\nsiguiente y que termina aquí.\n\n".repeat(15);
    let mut book = converted("cut.txt", paragraph.as_bytes());
    assert!(
        book.read("c0.xhtml")
            .contains("<p>Una frase que sigue en la línea siguiente y que termina aquí.</p>")
    );
}

#[test]
fn text_in_an_old_encoding() {
    let text =
        "El niño comió una piña en la montaña, según contó más tarde el señor García. ".repeat(4);
    let (contents, _, _) = encoding_rs::WINDOWS_1252.encode(&text);
    assert!(
        converted("old.txt", &contents)
            .read("c0.xhtml")
            .contains("El niño comió una piña")
    );
}

#[test]
fn long_text_is_cut_in_several_files() {
    let text = format!("{}\n\n", "palabra ".repeat(100)).repeat(200);
    let mut book = converted("long.txt", text.as_bytes());
    assert!(book.0.index_for_name("OEBPS/c2.xhtml").is_some());
    assert!(book.read("c1.xhtml").len() < 70_000);
}

#[test]
fn web_page_becomes_correct_xml() {
    let page = format!(
        "<!doctype html><html lang=es><head><title>Mi libro</title><meta name=author content=Ana><script>x()</script></head>\
         <body><p>Antes<br>de <b>todo</b><p>Uno &nbsp;<h1>Primero</h1><p>Va a <a href='#z'>z</a><img src='data:image/png;base64,{PIXEL}'>\
         <h2>Dentro</h2><p id=z onclick='x()'>Aquí<script>alert(1)</script></body></html>"
    );
    let mut book = converted("page.html", page.as_bytes());
    assert!(
        book.read("content.opf")
            .contains("<dc:title>Mi libro</dc:title><dc:creator>Ana</dc:creator><dc:language>es")
    );
    let first = book.read("c1.xhtml");
    assert!(first.contains("href=\"c2.xhtml#z\""), "{first}");
    assert!(first.contains("<img src=\"images/0\" alt=\"\"/>"));
    let second = book.read("c2.xhtml");
    assert!(second.contains("<p id=\"z\">Aquí</p>"), "{second}");
    assert!(!second.contains("alert"));
    assert!(book.read("nav.xhtml").contains(
        "<li><a href=\"c1.xhtml\">Primero</a><ol><li><a href=\"c2.xhtml\">Dentro</a></li></ol></li>"
    ));
}

#[test]
fn markdown() {
    let mut book = converted("notes.md", b"# One\n\nSome *text*.\n\n# Two\n\n- a\n- b\n");
    assert!(book.read("c0.xhtml").contains("<p>Some <em>text</em>.</p>"));
    assert!(book.read("c1.xhtml").contains("<li>a</li>"));
}

#[test]
fn fiction_book() {
    let text = format!(
        "<?xml version=\"1.0\" encoding=\"windows-1251\"?><FictionBook xmlns=\"http://www.gribuser.ru/xml/fictionbook/2.0\" \
         xmlns:l=\"http://www.w3.org/1999/xlink\"><description><title-info><author><first-name>Лев</first-name>\
         <last-name>Толстой</last-name></author><book-title>Война</book-title><coverpage><image l:href=\"#c.png\"/></coverpage>\
         <lang>ru</lang></title-info></description><body><section><title><p>Часть</p></title><section><title><p>Глава</p></title>\
         <p>Да <emphasis>нет</emphasis><a l:href=\"#n1\" type=\"note\">1</a></p><empty-line/></section></section></body>\
         <body name=\"notes\"><section id=\"n1\"><title><p>1</p></title><p>Нота</p></section></body>\
         <binary id=\"c.png\" content-type=\"image/png\">{PIXEL}</binary></FictionBook>"
    );
    let (contents, _, _) = encoding_rs::WINDOWS_1251.encode(&text);
    let mut book = converted("war.fb2", &contents);
    let package = book.read("content.opf");
    assert!(
        package.contains(
            "<dc:title>Война</dc:title><dc:creator>Лев Толстой</dc:creator><dc:language>ru"
        )
    );
    assert!(package.contains("properties=\"cover-image\""));
    let chapter = book.read("c2.xhtml");
    assert!(
        chapter.contains("<p>Да <em>нет</em><a href=\"c3.xhtml#n1\">1</a></p>"),
        "{chapter}"
    );
    assert!(book.read("c3.xhtml").contains("Нота"));

    let zipped = zipped(&[("war.fb2", &contents)]);
    assert!(
        converted("war.fb2.zip", &zipped)
            .read("content.opf")
            .contains("Война")
    );
}

#[test]
fn comic_has_its_pages_in_order() {
    let picture = pixel();
    let info = b"<ComicInfo><Series>Luna</Series><Number>3</Number><Manga>YesAndRightToLeft</Manga></ComicInfo>";
    let files: &[(&str, &[u8])] = &[
        ("page10.png", &picture),
        ("page9.png", &picture),
        ("__MACOSX/._page9.png", b"x"),
        ("bad.jpg", b"not a picture"),
        ("ComicInfo.xml", info),
    ];
    let mut book = converted("comic.cbz", &zipped(files));
    let package = book.read("content.opf");
    assert!(package.contains("<dc:title>Luna 3</dc:title>"));
    assert!(package.contains("pre-paginated"));
    assert!(package.contains("<spine page-progression-direction=\"rtl\"><itemref idref=\"p0\"/><itemref idref=\"p1\"/></spine>"));
    assert!(book.read("p0.xhtml").contains("width=1, height=1"));
}

#[test]
fn word_document() {
    let word = "xmlns:w=\"w\" xmlns:r=\"r\" xmlns:a=\"a\"";
    let document = format!(
        "<w:document {word}><w:body><w:p><w:pPr><w:pStyle w:val=\"Ttulo1\"/></w:pPr><w:r><w:t>Inicio</w:t></w:r></w:p>\
         <w:p><w:r><w:rPr><w:b/><w:i w:val=\"0\"/></w:rPr><w:t>Hola</w:t></w:r><w:r><w:footnoteReference w:id=\"2\"/></w:r></w:p>\
         <w:p><w:pPr><w:numPr/></w:pPr><w:r><w:t>uno</w:t></w:r></w:p><w:p><w:r><w:drawing><a:blip r:embed=\"i1\"/></w:drawing></w:r></w:p>\
         <w:tbl><w:tr><w:tc><w:p><w:r><w:t>celda</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>"
    );
    let styles = format!(
        "<w:styles {word}><w:style w:styleId=\"Ttulo1\"><w:name w:val=\"heading 1\"/></w:style></w:styles>"
    );
    let notes = format!(
        "<w:footnotes {word}><w:footnote w:id=\"2\"><w:p><w:r><w:t>Al pie</w:t></w:r></w:p></w:footnote></w:footnotes>"
    );
    let relations =
        "<Relationships><Relationship Id=\"i1\" Target=\"media/a.png\"/></Relationships>";
    let picture = pixel();
    let files: &[(&str, &[u8])] = &[
        ("word/document.xml", document.as_bytes()),
        ("word/styles.xml", styles.as_bytes()),
        ("word/footnotes.xml", notes.as_bytes()),
        ("word/_rels/document.xml.rels", relations.as_bytes()),
        ("word/media/a.png", &picture),
    ];
    let mut book = converted("doc.docx", &zipped(files));
    let chapter = book.read("c0.xhtml");
    assert!(chapter.contains("<h1>Inicio</h1>"));
    assert!(
        chapter.contains("<strong>Hola</strong><sup><a href=\"c1.xhtml#f2\""),
        "{chapter}"
    );
    assert!(chapter.contains("<ul><li>uno</li></ul>\n<p><img src=\"images/0\""));
    assert!(chapter.contains("<td><p>celda</p>"));
    assert!(book.read("c1.xhtml").contains("1. Al pie"));
}

#[test]
fn kindle_book() {
    // Made from an EPUB, because there aren't any small free ones
    let source = temporary("kindle.md");
    let middle = temporary("kindle-source.epub");
    std::fs::write(
        &source,
        "# Uno\n\nTexto del capítulo.\n\n# Dos\n\nMás texto.\n",
    )
    .unwrap();
    convert(&source, "kindle.md", &middle).unwrap();
    for (format, name) in [
        (boko::Format::Azw3, "book.azw3"),
        (boko::Format::Kfx, "book.kfx"),
    ] {
        let mut contents = Cursor::new(Vec::new());
        boko::Book::open(&middle)
            .unwrap()
            .export(format, &mut contents)
            .unwrap();
        let mut book = converted(name, contents.get_ref());
        let files = names(&book.0);
        let mut text = String::new();
        for file in files.iter().filter(|file| ends_with(file, "html")) {
            book.0
                .by_name(file)
                .unwrap()
                .read_to_string(&mut text)
                .unwrap();
        }
        assert!(text.contains("Texto del capítulo."), "{name}: {files:?}");
    }
}

#[test]
fn what_cannot_be_read() {
    assert!(matches!(failure("a.bin", &[0, 1, 2, 3]), Failure::Unknown));
    assert!(matches!(failure("empty.txt", b""), Failure::Unknown));
    assert!(matches!(
        failure("a.zip", &zipped(&[("a.exe", b"x")])),
        Failure::Unknown
    ));
    assert!(matches!(
        failure("a.kfx", b"\xeaDRMION\xee"),
        Failure::Protected
    ));
    assert!(matches!(
        failure("bad.fb2", b"<FictionBook><body>"),
        Failure::Damaged(_)
    ));
    let mut protected = vec![0; 200];
    protected[60..68].copy_from_slice(b"BOOKMOBI");
    protected[78..82].copy_from_slice(&100u32.to_be_bytes());
    protected[113] = 2;
    assert!(matches!(failure("a.azw", &protected), Failure::Protected));
    protected[113] = 0;
    assert!(!matches!(failure("b.mobi", &protected), Failure::Protected));
}

#[test]
fn an_epub_stays_as_it_is() {
    let input = temporary("same.epub");
    std::fs::write(&input, zipped(&[("META-INF/container.xml", b"<a/>")])).unwrap();
    assert!(!convert(&input, "same.epub", &temporary("same-output.epub")).unwrap());
}
