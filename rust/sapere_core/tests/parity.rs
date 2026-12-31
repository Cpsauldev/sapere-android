//! Compares the core with the Dart implementation on real notes.
//!
//! `test/rust_core_reference_test.dart` writes the files in `reference/` and
//! describes their columns.

use std::fs;
use std::path::{Path, PathBuf};

use sapere_core::bson::{Document, Value};
use sapere_core::note::{Error, Note, Shape, Stroke, describe_content, has_other_content};

fn repository() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../..")
}

/// All notes in the repository's tests.
fn notes() -> Vec<PathBuf> {
    let mut notes: Vec<_> = ["test/demo_notes", "test/sbn_examples"]
        .iter()
        .flat_map(|directory| fs::read_dir(repository().join(directory)).unwrap())
        .map(|entry| entry.unwrap().path())
        .filter(|path| {
            path.extension()
                .is_some_and(|extension| extension == "sbn2" || extension == "sbn")
        })
        .collect();
    notes.sort();
    assert!(!notes.is_empty());
    notes
}

fn read<'a>(path: &Path, bytes: &'a [u8]) -> Note<'a> {
    if path.extension().unwrap() == "sbn" {
        Note::read_json(str::from_utf8(bytes).unwrap()).unwrap()
    } else {
        Note::read(bytes).unwrap()
    }
}

/// 32-bit FNV-1a
fn hash(bytes: &[u8]) -> u32 {
    bytes.iter().fold(0x811c_9dc5, |hash, byte| {
        (hash ^ u32::from(*byte)).wrapping_mul(0x0100_0193)
    })
}

fn name(path: &Path) -> &str {
    path.file_name().unwrap().to_str().unwrap()
}

/// `Stroke.length` in Dart.
fn length(stroke: &Stroke) -> usize {
    match &stroke.shape {
        Shape::Freehand(points) => points.len(),
        Shape::Circle { .. } => 24,
        Shape::Rectangle { .. } => 64,
    }
}

fn describe(page: usize, stroke: &mut Stroke) -> [f64; 6] {
    let outline = stroke.outline();
    let next = outline.iter().cycle().skip(1);
    let area = outline.iter().zip(next).map(|(a, b)| a.x * b.y - b.x * a.y);
    [
        page as f64,
        outline.len() as f64,
        length(stroke) as f64,
        outline.iter().map(|point| point.x).sum(),
        outline.iter().map(|point| point.y).sum(),
        area.sum(),
    ]
}

#[test]
fn strokes_match_dart() {
    let references = Path::new(env!("CARGO_MANIFEST_DIR")).join("tests/reference");
    let mut compared = 0;
    for path in notes() {
        let Ok(reference) = fs::read_to_string(references.join(format!("{}.tsv", name(&path))))
        else {
            continue;
        };
        let bytes = fs::read(&path).unwrap();
        let mut note = read(&path, &bytes);

        let mut reference = reference.lines();
        let saved = reference.next().unwrap();
        if saved != "-" {
            assert_eq!(
                hash(&note.write().unwrap()).to_string(),
                saved,
                "{}",
                name(&path)
            );
        }

        let found: Vec<_> = note
            .pages
            .iter_mut()
            .enumerate()
            .flat_map(|(index, page)| page.strokes.iter_mut().map(move |s| describe(index, s)))
            .collect();

        assert_eq!(found.len(), reference.clone().count(), "{}", name(&path));
        for (index, (found, line)) in found.iter().zip(reference).enumerate() {
            let expected: Vec<f64> = line.split('\t').map(|n| n.parse().unwrap()).collect();
            for (found, expected) in found.iter().zip(expected) {
                assert!(
                    (found - expected).abs() < 0.01,
                    "stroke {index} of {}: {found} instead of {expected}",
                    name(&path)
                );
            }
            compared += 1;
        }
    }
    assert!(compared > 100, "only {compared} strokes compared");
}

#[test]
fn an_unknown_field_survives_saving() {
    let bytes = Document(vec![
        ("v".into(), Value::Int32(19)),
        ("new".into(), Value::Bool(true)),
    ])
    .encode();
    let saved = Note::read(&bytes).unwrap().write().unwrap();
    let saved = Note::read(&saved).unwrap();
    assert_eq!(saved.document.get("new"), Some(&Value::Bool(true)));
}

#[test]
fn saving_keeps_every_stroke() {
    for path in notes() {
        let bytes = fs::read(&path).unwrap();
        let note = read(&path, &bytes);
        let first = note.write().unwrap();
        // Saving rounds the numbers in old notes, so compare from there on
        let again = Note::read(&first).unwrap();
        assert_eq!(again.pages.len(), note.pages.len(), "{}", name(&path));
        for (again, page) in again.pages.iter().zip(&note.pages) {
            assert_eq!(again.size, page.size);
            assert_eq!(again.strokes.len(), page.strokes.len());
        }
        assert!(again.write().unwrap() == first, "{} changed", name(&path));
    }
}

#[test]
fn a_note_from_a_newer_app_is_not_saved() {
    let bytes = Document(vec![("v".into(), Value::Int32(20))]).encode();
    assert_eq!(Note::read(&bytes).unwrap().write(), Err(Error::TooNew(20)));
}

#[test]
fn old_images_move_to_their_own_files() {
    let path = repository().join("test/sbn_examples/v11_image_svg.sbn");
    let bytes = fs::read(&path).unwrap();
    let note = read(&path, &bytes);
    assert_eq!(note.inline_assets.len(), 1);
    assert!(note.inline_assets[0].starts_with(b"<svg"));

    let saved = note.write().unwrap();
    let saved = Note::read(&saved).unwrap();
    assert_eq!(saved.version, 19);
    assert!(saved.inline_assets.is_empty());
    let content = describe_content(&saved.pages[0].document);
    assert_eq!(content["i"][0]["a"], 0);
    assert_eq!(content["i"][0]["e"], ".svg");
    assert_eq!(content["i"][0]["x"], 178.0);
}

#[test]
fn an_image_with_its_own_contents_gets_an_index() {
    let json =
        r#"{"v": 5, "i": [{"i": 0, "b": [1, 2, 255]}, {"i": 1, "e": ".svg", "b": "<svg/>"}]}"#;
    let note = Note::read_json(json).unwrap();
    assert_eq!(note.inline_assets, [vec![1, 2, 255], b"<svg/>".to_vec()]);
    assert_eq!(describe_content(&note.pages[1].document)["i"][0]["a"], 1);
    assert!(has_other_content(&note.pages[1].document));
}
