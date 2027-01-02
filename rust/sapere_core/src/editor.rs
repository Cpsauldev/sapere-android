//! An open note: what is on its pages, and what can be undone.

use std::collections::HashMap;
use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering};

use crate::bson::{Document, Value};
use crate::freehand::Vec2;
use crate::note::{
    self, DEFAULT_PAGE_SIZE, Error, Note, Page, Pen, Stroke, all_images_mut, has_other_content,
};
use crate::shapes;

/// How many edits can be undone.
const MAX_HISTORY: usize = 100;

/// How much of a stroke or image has to be inside the lasso to select it.
const MIN_PART_INSIDE: f64 = 0.7;

/// A stroke on a page.
#[derive(Clone, Debug)]
pub struct Item {
    /// Changes whenever the stroke does, so it can be the key of a cache.
    pub id: i64,
    pub stroke: Stroke,
    pub outline: Vec<Vec2>,
}

/// The ids of some strokes and images on the same page.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Selection {
    pub strokes: Vec<i64>,
    pub images: Vec<i64>,
}

impl Selection {
    pub fn is_empty(&self) -> bool {
        self.strokes.is_empty() && self.images.is_empty()
    }
}

/// The background of every page.
#[derive(Clone, Debug, PartialEq)]
pub struct Paper {
    pub pattern: String,
    /// ARGB. The app's default if it's `None`.
    pub color: Option<u32>,
    pub line_height: i64,
    pub line_thickness: i64,
}

/// A page of a PDF to add to a note.
pub struct PdfPage {
    /// Its position in the file.
    pub index: usize,
    pub size: Vec2,
}

#[derive(Clone)]
struct EditorPage {
    /// Stays the same when the page changes or moves.
    id: u64,
    size: Vec2,
    items: Vec<Arc<Item>>,
    /// Images and typed text, as they are in the file.
    document: Document<'static>,
}

/// The patterns with parts, which are made for a sheet of the usual shape.
fn is_template(pattern: &str) -> bool {
    matches!(pattern, "eisenhower" | "franklin") || is_journal(pattern)
}

/// The ones that only a dot journal has.
fn is_journal(pattern: &str) -> bool {
    pattern.starts_with("bullet-")
}

/// How many letters are on a line of typed text at least, to know how far down it can be.
const SHORT_LINE: usize = 25;

impl EditorPage {
    /// Its own one, if it isn't the one of the note.
    fn pattern(&self) -> Option<&str> {
        match self.document.get(note::PATTERN)? {
            Value::String(pattern) => Some(pattern),
            _ => None,
        }
    }

    fn is_template(&self) -> bool {
        self.pattern().is_some_and(is_template)
    }

    /// The one of a usual sheet, or its own if there is something below that.
    fn template_height(&self, line_height: i64) -> f64 {
        let usual = self.size.x * DEFAULT_PAGE_SIZE.y / DEFAULT_PAGE_SIZE.x;
        if self.size.y > usual && self.reaches_below(usual, line_height) {
            self.size.y
        } else {
            usual
        }
    }

    /// Whether something could be left out if the page ended at `height`.
    fn reaches_below(&self, height: f64, line_height: i64) -> bool {
        let strokes = self.items.iter().flat_map(|item| &item.outline);
        strokes.map(|point| point.y).any(|y| y > height)
            || self.images().any(|image| image_bounds(image).1.y > height)
            || self.document.get("mn").is_some()
            || self.text_lines() as f64 * line_height as f64 > height
    }

    /// More than the lines that the typed text has. Titles are up to twice as tall.
    fn text_lines(&self) -> usize {
        let Some(text) = self.document.get("q").map(note::to_json) else {
            return 0;
        };
        let operations = text.as_array().into_iter().flatten();
        let text: String = operations
            .filter_map(|operation| operation["insert"].as_str())
            .collect();
        let lines = text.lines();
        lines
            .map(|line| line.chars().count() / SHORT_LINE + 1)
            .sum::<usize>()
            + 2
    }

    fn is_empty(&self) -> bool {
        self.items.is_empty() && !has_other_content(&self.document)
    }

    fn insert(&mut self, item: Item) {
        let order = item.stroke.drawing_order();
        let index = self
            .items
            .partition_point(|item| item.stroke.drawing_order() <= order);
        self.items.insert(index, Arc::new(item));
    }

    fn images(&self) -> impl Iterator<Item = &Document<'static>> {
        let images = self.document.get("i").and_then(Value::as_array);
        images
            .unwrap_or(&[])
            .iter()
            .filter_map(|image| image.as_document())
    }

    fn images_mut(&mut self) -> &mut Vec<Value<'static>> {
        if self
            .document
            .get("i")
            .and_then(|images| images.as_array())
            .is_none()
        {
            self.document.set("i", Value::Array(Vec::new()));
        }
        self.document
            .0
            .iter_mut()
            .find_map(|(key, value)| match value {
                Value::Array(images) if key == "i" => Some(images),
                _ => None,
            })
            .expect("the list of images was just created")
    }

    /// Removes the selected strokes and images, and returns them.
    fn take(&mut self, selection: &Selection) -> (Vec<Arc<Item>>, Vec<Value<'static>>) {
        let items = std::mem::take(&mut self.items);
        let (taken, kept) = items
            .into_iter()
            .partition(|item| selection.strokes.contains(&item.id));
        self.items = kept;
        if selection.images.is_empty() {
            return (taken, Vec::new());
        }
        let images = std::mem::take(self.images_mut());
        let (taken_images, kept) = images
            .into_iter()
            .partition(|image| is_selected(image, selection));
        *self.images_mut() = kept;
        (taken, taken_images)
    }
}

/// Everything that can be undone. Copies share what is the same.
#[derive(Clone)]
struct State {
    pages: Vec<Arc<EditorPage>>,
    paper: Arc<Paper>,
}

/// Audio that goes with the note. It isn't part of what can be undone, so that
/// undoing what was written meanwhile can't lose it.
struct Recording {
    /// As it is in the file. Its `a` is the number of the audio file.
    details: serde_json::Value,
    /// The page that it was recorded for, which may have been deleted.
    page: Option<u64>,
}

pub struct Editor {
    /// Its pages and paper are out of date: `state` has the current ones.
    note: Note<'static>,
    state: State,
    recordings: Vec<Recording>,
    /// Goes up with each change to what is shown at that position.
    revisions: Vec<i64>,
    next_id: i64,
    next_image_id: i64,
    undo: Vec<State>,
    redo: Vec<State>,
    /// The eraser is on the page, so what it removes is undone together.
    is_erasing: bool,
}

impl Editor {
    pub fn new(mut note: Note<'static>) -> Self {
        let mut next_id = 0;
        let pages = std::mem::take(&mut note.pages)
            .into_iter()
            .map(|page| {
                let strokes = page.strokes.into_iter();
                Arc::new(EditorPage {
                    id: new_page_id(),
                    size: page.size,
                    items: strokes
                        .map(|stroke| Arc::new(new_item(&mut next_id, stroke)))
                        .collect(),
                    document: page.document,
                })
            })
            .collect();
        let integer = |key| note.document.get(key).and_then(Value::as_i64);
        let paper = Paper {
            pattern: note
                .document
                .get("p")
                .and_then(Value::as_str)
                .unwrap_or("")
                .to_owned(),
            color: integer("b").map(|color| color as u32),
            line_height: integer("l").unwrap_or(40),
            line_thickness: integer("lt").unwrap_or(3),
        };
        let is_too_new = note.is_too_new();
        let mut recordings = serde_json::Value::Null;
        if !is_too_new {
            recordings = note
                .document
                .take(note::RECORDINGS)
                .map_or(recordings, |recordings| note::to_json(&recordings));
            // It depends on whether there are recordings when it's saved
            note.version = note.version.min(note::SBN_VERSION);
        }
        let mut editor = Self {
            note,
            recordings: Vec::new(),
            state: State {
                pages,
                paper: Arc::new(paper),
            },
            revisions: Vec::new(),
            next_id,
            next_image_id: 0,
            undo: Vec::new(),
            redo: Vec::new(),
            is_erasing: false,
        };
        editor.identify_images();
        editor.keep_blank_page();
        editor.set_recordings(recordings);
        editor.revisions = vec![0; editor.page_count()];
        editor
    }

    pub fn note(&self) -> &Note<'static> {
        &self.note
    }

    pub fn paper(&self) -> &Paper {
        &self.state.paper
    }

    pub fn page_count(&self) -> usize {
        self.state.pages.len()
    }

    pub fn page_size(&self, page: usize) -> Option<Vec2> {
        Some(self.state.pages.get(page)?.size)
    }

    /// Goes up with each change to what is shown at that position.
    pub fn revision(&self, page: usize) -> i64 {
        self.revisions.get(page).copied().unwrap_or(0)
    }

    /// The strokes on a page in drawing order.
    pub fn items(&self, page: usize) -> &[Arc<Item>] {
        self.state.pages.get(page).map_or(&[], |page| &page.items)
    }

    /// The images and typed text of a page. See [`note::describe_content`].
    pub fn content(&self, page: usize) -> serde_json::Value {
        let empty = Document::default();
        let page = self.state.pages.get(page);
        note::describe_content(page.map_or(&empty, |page| &page.document))
    }

    // Strokes

    /// Adds a finished stroke. Does nothing if the page doesn't exist.
    pub fn add(&mut self, page: usize, mut stroke: Stroke) {
        if page >= self.page_count() {
            return;
        }
        stroke.options.is_complete = true;
        let item = new_item(&mut self.next_id, stroke);
        self.edit(|state| state.page(page).insert(item));
    }

    /// Removes the strokes within `reach` of `position`, and tells whether
    /// there were any. Everything until [`Self::finish_erasing`] is undone
    /// together.
    pub fn erase(&mut self, page: usize, position: Vec2, reach: f64) -> bool {
        let is_kept = |item: &Arc<Item>| !item.stroke.touches(position, reach);
        if self.items(page).iter().all(is_kept) {
            return false;
        }
        let before = self.state.clone();
        self.state.page(page).items.retain(is_kept);
        self.commit(before, self.is_erasing);
        self.is_erasing = true;
        true
    }

    pub fn finish_erasing(&mut self) {
        self.is_erasing = false;
    }

    // Selection

    /// What is inside a line drawn around it.
    pub fn select(&self, page: usize, lasso: &[Vec2]) -> Selection {
        let Some(page) = self.state.pages.get(page) else {
            return Selection::default();
        };
        let part_inside = |points: &[Vec2]| {
            let inside = points.iter().filter(|point| is_inside(**point, lasso));
            inside.count() as f64 / points.len().max(1) as f64
        };
        Selection {
            strokes: page
                .items
                .iter()
                .filter(|item| part_inside(&item.outline) > MIN_PART_INSIDE)
                .map(|item| item.id)
                .collect(),
            images: page
                .images()
                .filter(|image| part_inside(&grid(image_bounds(image))) >= MIN_PART_INSIDE)
                .filter_map(image_id)
                .collect(),
        }
    }

    /// The topmost stroke or image at `position`.
    pub fn select_at(&self, page: usize, position: Vec2, reach: f64) -> Selection {
        let mut selection = Selection::default();
        let Some(page) = self.state.pages.get(page) else {
            return selection;
        };
        let mut items = page.items.iter().rev();
        if let Some(item) = items.find(|item| item.stroke.touches(position, reach)) {
            selection.strokes.push(item.id);
            return selection;
        }
        let images: Vec<_> = page.images().collect();
        let image = images.into_iter().rev().find(|image| {
            let (from, to) = image_bounds(image);
            (from.x..=to.x).contains(&position.x) && (from.y..=to.y).contains(&position.y)
        });
        selection.images.extend(image.and_then(image_id));
        selection
    }

    /// The top left and bottom right corners of what is selected.
    pub fn selection_bounds(&self, page: usize, selection: &Selection) -> Option<(Vec2, Vec2)> {
        let page = self.state.pages.get(page)?;
        let mut corners = Vec::new();
        for item in &page.items {
            if selection.strokes.contains(&item.id) && !item.outline.is_empty() {
                let (from, to) = shapes::bounds(&item.outline);
                corners.extend([from, to]);
            }
        }
        for image in page.images() {
            if image_id(image).is_some_and(|id| selection.images.contains(&id)) {
                let (from, to) = image_bounds(image);
                corners.extend([from, to]);
            }
        }
        (!corners.is_empty()).then(|| shapes::bounds(&corners))
    }

    /// Resizes the selection from the page's top left corner and then moves
    /// it, maybe to another page.
    pub fn transform(
        &mut self,
        page: usize,
        selection: &Selection,
        to_page: usize,
        scale: f64,
        offset: Vec2,
    ) -> Selection {
        if page.max(to_page) >= self.page_count() || selection.is_empty() {
            return selection.clone();
        }
        let mut moved = Selection {
            strokes: Vec::new(),
            images: selection.images.clone(),
        };
        let mut next_id = self.next_id;
        self.edit(|state| {
            if page == to_page {
                // Images keep their order
                for image in state.page(page).images_mut_if(selection) {
                    transform_image(image, scale, offset);
                }
            }
            let in_place = Selection {
                strokes: selection.strokes.clone(),
                images: Vec::new(),
            };
            let taken = if page == to_page {
                &in_place
            } else {
                selection
            };
            let (items, mut images) = state.page(page).take(taken);
            let target = state.page(to_page);
            for item in items {
                let mut stroke = item.stroke.clone();
                stroke.transform(scale, offset);
                let item = new_item(&mut next_id, stroke);
                moved.strokes.push(item.id);
                target.insert(item);
            }
            for image in &mut images {
                if let Value::Document(image) = image {
                    transform_image(image, scale, offset);
                }
            }
            if !images.is_empty() {
                target.images_mut().extend(images);
            }
        });
        self.next_id = next_id;
        moved
    }

    pub fn delete(&mut self, page: usize, selection: &Selection) {
        if page < self.page_count() && !selection.is_empty() {
            self.edit(|state| {
                state.page(page).take(selection);
            });
        }
    }

    /// Changes the color of the selected strokes. Highlighters stay as
    /// transparent as they are.
    pub fn recolor(&mut self, page: usize, selection: &Selection, color: u32) -> Selection {
        const ALPHA: u32 = 0xff00_0000;
        if page >= self.page_count() || selection.strokes.is_empty() {
            return selection.clone();
        }
        let mut recolored = Selection {
            strokes: Vec::new(),
            images: selection.images.clone(),
        };
        let mut next_id = self.next_id;
        self.edit(|state| {
            let page = state.page(page);
            let strokes = Selection {
                strokes: selection.strokes.clone(),
                images: Vec::new(),
            };
            for item in page.take(&strokes).0 {
                let mut stroke = item.stroke.clone();
                let alpha = if stroke.pen == Pen::Highlighter {
                    stroke.color & ALPHA
                } else {
                    ALPHA
                };
                stroke.color = color & !ALPHA | alpha;
                let item = new_item(&mut next_id, stroke);
                recolored.strokes.push(item.id);
                page.insert(item);
            }
        });
        self.next_id = next_id;
        recolored
    }

    /// The selection as a document that [`Self::paste`] reads.
    pub fn copy(&self, page: usize, selection: &Selection) -> Vec<u8> {
        let mut copy = Document::default();
        if let Some(page) = self.state.pages.get(page) {
            let items = page.items.iter();
            let items = items.filter(|item| selection.strokes.contains(&item.id));
            let strokes = items.map(|item| Value::Document(item.stroke.to_document(0)));
            copy.set("s", Value::Array(strokes.collect()));
            let images = page.images().cloned().map(Value::Document);
            let images = images.filter(|image| is_selected(image, selection));
            copy.set("i", Value::Array(images.collect()));
        }
        copy.encode()
    }

    /// Adds what was copied from this or another note. `new_asset` tells
    /// which file has an image, from its number in the original note.
    pub fn paste(
        &mut self,
        page: usize,
        copy: &[u8],
        offset: Vec2,
        new_asset: impl Fn(i64) -> i64,
    ) -> Result<Selection, Error> {
        let mut selection = Selection::default();
        let copied = Page::read(Document::decode(copy)?.into_owned())?;
        if page >= self.page_count() {
            return Ok(selection);
        }
        let mut items = Vec::new();
        for mut stroke in copied.strokes {
            stroke.transform(1.0, offset);
            let item = new_item(&mut self.next_id, stroke);
            selection.strokes.push(item.id);
            items.push(item);
        }
        let mut document = copied.document;
        let mut images = Vec::new();
        for image in all_images_mut(&mut document) {
            transform_image(image, 1.0, offset);
            if let Some(asset) = image.get("a").and_then(Value::as_i64) {
                image.set("a", note::write_integer(new_asset(asset)));
            }
            selection.images.push(self.identify(image));
            images.push(Value::Document(image.clone()));
        }
        self.edit(|state| {
            let page = state.page(page);
            for item in items {
                page.insert(item);
            }
            if !images.is_empty() {
                page.images_mut().extend(images);
            }
        });
        Ok(selection)
    }

    // Images

    /// Adds an image in the format of the file.
    pub fn add_image(&mut self, page: usize, image: serde_json::Value) -> Result<Selection, Error> {
        let Value::Document(mut image) = note::from_json(image) else {
            return Err(Error::BadField("i"));
        };
        if page >= self.page_count() {
            return Ok(Selection::default());
        }
        let id = self.identify(&mut image);
        self.edit(|state| state.page(page).images_mut().push(Value::Document(image)));
        Ok(Selection {
            strokes: Vec::new(),
            images: vec![id],
        })
    }

    /// Sets whether the dark theme inverts an image. Every image used to have a
    /// true `v` without anybody choosing it, so what the person wants is in `inv`.
    /// The Flutter app only knows `v`.
    pub fn set_invertible(&mut self, page: usize, id: i64, is_invertible: bool) {
        let selection = Selection {
            strokes: Vec::new(),
            images: vec![id],
        };
        if page < self.page_count() {
            self.edit(|state| {
                for image in state.page(page).images_mut_if(&selection) {
                    image.set("v", Value::Bool(is_invertible));
                    image.set("inv", Value::Bool(is_invertible));
                }
            });
        }
    }

    /// Makes an image the background of its page. The previous background
    /// becomes an image, as it does with `None`.
    pub fn set_background_image(&mut self, page: usize, id: Option<i64>) {
        if page >= self.page_count() {
            return;
        }
        let selection = Selection {
            strokes: Vec::new(),
            images: id.into_iter().collect(),
        };
        self.edit(|state| {
            let page = state.page(page);
            let previous = page.document.remove("b");
            if let Some(image) = page.take(&selection).1.pop() {
                page.document.set("b", image);
            }
            if let Some(Value::Document(mut image)) = previous {
                fit_on_page(&mut image, page.size);
                page.images_mut().push(Value::Document(image));
            }
        });
    }

    // Typed text

    /// Replaces the typed text of a page with a list of Quill operations.
    /// With `is_same_edit`, it's undone together with the previous edit.
    pub fn set_text(&mut self, page: usize, text: serde_json::Value, is_same_edit: bool) {
        if page >= self.page_count() {
            return;
        }
        let is_empty = text.as_array().is_none_or(|operations| {
            operations.is_empty() || operations.len() == 1 && operations[0]["insert"] == "\n"
        });
        let before = self.state.clone();
        let document = &mut self.state.page(page).document;
        if is_empty {
            document.remove("q");
        } else {
            document.set("q", note::from_json(text));
        }
        self.commit(before, is_same_edit);
    }

    // Margin notes

    /// Replaces what the reading assistant wrote in the margin of a page.
    pub fn set_margin_notes(&mut self, page: usize, notes: serde_json::Value) {
        if page >= self.page_count() {
            return;
        }
        self.edit(|state| {
            let document = &mut state.page(page).document;
            if notes.as_array().is_none_or(Vec::is_empty) {
                document.remove("mn");
            } else {
                document.set("mn", note::from_json(notes));
            }
        });
    }

    // Contents

    /// The titles of the pages that have one, in order. The `p` of each is its page.
    pub fn headings(&self) -> serde_json::Value {
        let pages = self.state.pages.iter().enumerate();
        pages
            .filter_map(|(index, page)| {
                let mut heading = note::to_json(page.document.get(note::HEADING)?);
                heading.as_object_mut()?.insert("p".into(), index.into());
                Some(heading)
            })
            .collect()
    }

    /// Gives a page a title in the contents, or removes it with `None`.
    pub fn set_heading(&mut self, page: usize, heading: Option<serde_json::Value>) {
        if page >= self.page_count() {
            return;
        }
        self.edit(|state| {
            let document = &mut state.page(page).document;
            match heading {
                Some(heading) => document.set(note::HEADING, note::from_json(heading)),
                None => drop(document.remove(note::HEADING)),
            }
        });
    }

    // Pages

    /// Adds an empty page, as big as the one before it. With `is_same_edit`,
    /// it's undone together with the previous edit.
    pub fn insert_page(&mut self, index: usize, is_same_edit: bool) {
        let index = index.min(self.page_count());
        let neighbor = self.state.pages.get(index.saturating_sub(1));
        let size = neighbor.map_or(DEFAULT_PAGE_SIZE, |page| page.size);
        let before = self.state.clone();
        self.state.pages.insert(index, blank_page(size));
        self.is_erasing = false;
        self.commit(before, is_same_edit);
    }

    /// Makes the paper taller, to at least `ratio` times its width. Documents
    /// keep their shape. Templates have the usual one, also if they were made
    /// taller before and have nothing below. It can't be undone, and only
    /// saving the note keeps it.
    pub fn fill_height(&mut self, ratio: f64) {
        self.resize_paper(|page, is_template, line_height| {
            let height = if is_template {
                page.template_height(line_height)
            } else {
                page.size.y.max(page.size.x * ratio)
            };
            Vec2::new(page.size.x, height)
        });
    }

    /// Gives the paper the shape of a screen whose height is `ratio` times its
    /// width, and only the size that what is on it needs. The typed text is
    /// `text_height` tall on a page of the usual width. It can become smaller,
    /// so that turning the screen again and again doesn't make it grow.
    /// Templates fill it too. It can't be undone, and only saving the note
    /// keeps it.
    pub fn fit_screen(&mut self, ratio: f64, text_height: f64) {
        let side = DEFAULT_PAGE_SIZE.x;
        let mut needed = Vec2::new(side, side.max(text_height));
        // Also what undoing would bring back
        let states = self.undo.iter().chain(&self.redo).chain([&self.state]);
        for page in states.flat_map(|state| &state.pages) {
            let strokes = page.items.iter().filter(|item| !item.outline.is_empty());
            let strokes = strokes.map(|item| shapes::bounds(&item.outline).1);
            for corner in strokes.chain(page.images().map(|image| image_bounds(image).1)) {
                needed = Vec2::new(needed.x.max(corner.x), needed.y.max(corner.y));
            }
        }
        let width = needed.x.max(needed.y / ratio);
        self.resize_paper(|_, _, _| Vec2::new(width, width * ratio));
    }

    /// Documents keep their shape.
    fn resize_paper(&mut self, resized: impl Fn(&EditorPage, bool, i64) -> Vec2) {
        let before = self.state.clone();
        // The states share the pages that are the same, and have to keep sharing them
        let mut done = HashMap::new();
        let states = self.undo.iter_mut().chain(&mut self.redo);
        for state in states.chain([&mut self.state]) {
            let is_template = state.has_only_templates();
            for page in &mut state.pages {
                if background(page).is_some() {
                    continue;
                }
                let is_template = is_template || page.is_template();
                let size = resized(page, is_template, state.paper.line_height);
                if size == page.size {
                    continue;
                }
                let new = done.entry(Arc::as_ptr(page)).or_insert_with(|| {
                    let mut new = EditorPage::clone(page);
                    new.size = size;
                    (Arc::clone(page), Arc::new(new))
                });
                *page = Arc::clone(&new.1);
            }
        }
        self.review(&before);
    }

    /// Adds the copy after the page. The topic still starts only once.
    pub fn duplicate_page(&mut self, index: usize) {
        let Some(page) = self.state.pages.get(index) else {
            return;
        };
        let mut copy = EditorPage::clone(page);
        copy.id = new_page_id();
        copy.document.remove(note::HEADING);
        for item in &mut copy.items {
            self.next_id += 1;
            Arc::make_mut(item).id = self.next_id;
        }
        for image in all_images_mut(&mut copy.document) {
            self.identify(image);
        }
        self.edit(|state| state.pages.insert(index + 1, Arc::new(copy)));
    }

    pub fn delete_page(&mut self, index: usize) {
        if index < self.page_count() {
            self.edit(|state| {
                state.pages.remove(index);
            });
        }
    }

    /// The page keeps its title in the contents and its pattern.
    pub fn clear_page(&mut self, index: usize) {
        if let Some(size) = self.page_size(index) {
            self.edit(|state| {
                let mut page = EditorPage::clone(&blank_page(size));
                page.id = state.pages[index].id;
                for key in [note::HEADING, note::PATTERN] {
                    if let Some(value) = state.pages[index].document.get(key) {
                        page.document.set(key, value.clone());
                    }
                }
                state.pages[index] = Arc::new(page);
            });
        }
    }

    pub fn move_page(&mut self, from: usize, to: usize) {
        if from.max(to) < self.page_count() && from != to {
            self.edit(|state| {
                let page = state.pages.remove(from);
                state.pages.insert(to, page);
            });
        }
    }

    /// Adds the pages of a PDF before the blank page at the end, and returns
    /// the position of the first one. `asset` is the number of its file.
    pub fn insert_pdf(&mut self, asset: i64, pdf: &[PdfPage]) -> usize {
        let index = self.page_count() - 1;
        let pages: Vec<_> = pdf
            .iter()
            .map(|pdf_page| {
                let size = normal_page_size(pdf_page.size);
                let mut image = Document::default();
                self.identify(&mut image);
                image.set("e", Value::String(".pdf".into()));
                image.set("i", Value::Int32(0));
                image.set("v", Value::Bool(true));
                image.set("f", Value::Int32(1));
                for (key, value) in [
                    ("x", 0.0),
                    ("y", 0.0),
                    ("w", size.x),
                    ("h", size.y),
                    ("nw", pdf_page.size.x),
                    ("nh", pdf_page.size.y),
                ] {
                    image.set(key, Value::Double(value));
                }
                image.set("a", note::write_integer(asset));
                image.set("pdfi", note::write_integer(pdf_page.index as i64));
                let mut document = Document::default();
                document.set("b", Value::Document(image));
                Arc::new(EditorPage {
                    id: new_page_id(),
                    size,
                    items: Vec::new(),
                    document,
                })
            })
            .collect();
        if !pages.is_empty() {
            self.edit(|state| {
                state.pages.splice(index..index, pages);
            });
        }
        index
    }

    pub fn set_paper(&mut self, paper: Paper) {
        if paper != *self.state.paper {
            self.edit(|state| {
                state.paper = Arc::new(paper);
                state.shape_templates();
            });
        }
    }

    /// Gives a page a pattern of its own, or the one of the note with `None`.
    pub fn set_page_pattern(&mut self, page: usize, pattern: Option<String>) {
        if page >= self.page_count() {
            return;
        }
        self.edit(|state| {
            let document = &mut state.page(page).document;
            match pattern {
                Some(pattern) => document.set(note::PATTERN, Value::String(pattern.into())),
                None => drop(document.remove(note::PATTERN)),
            }
            state.shape_templates();
        });
    }

    /// What the lists show instead of the first page, as JSON. Its `a` is the
    /// number of an image. The Flutter app doesn't know it.
    pub fn cover(&self) -> Option<&str> {
        match self.note.document.get("cover")? {
            Value::String(cover) => Some(cover),
            _ => None,
        }
    }

    /// It isn't part of what can be undone, because it isn't on the pages.
    pub fn set_cover(&mut self, cover: Option<String>) {
        match cover {
            Some(cover) => self.note.document.set("cover", Value::String(cover.into())),
            None => drop(self.note.document.remove("cover")),
        }
    }

    fn cover_image(&self) -> Option<i64> {
        let cover: serde_json::Value = serde_json::from_str(self.cover()?).ok()?;
        cover.get("a")?.as_i64()
    }

    // Recordings

    fn recording_files(&self) -> impl Iterator<Item = i64> {
        let recordings = self.recordings.iter();
        recordings.filter_map(|recording| recording.details.get("a")?.as_i64())
    }

    /// The recordings as a JSON array. The `p` of each one is its page now.
    pub fn recordings(&self) -> serde_json::Value {
        let recordings = self.recordings.iter().map(|recording| {
            let mut details = recording.details.clone();
            let mut pages = self.state.pages.iter();
            let page = pages.position(|page| Some(page.id) == recording.page);
            if let Some(details) = details.as_object_mut() {
                details.remove("p");
                if let Some(page) = page {
                    details.insert("p".into(), page.into());
                }
            }
            details
        });
        recordings.collect()
    }

    /// Replaces the recordings with the ones of a JSON array.
    pub fn set_recordings(&mut self, recordings: serde_json::Value) {
        let serde_json::Value::Array(recordings) = recordings else {
            return;
        };
        let recordings = recordings.into_iter().map(|details| {
            let page = details.get("p").and_then(serde_json::Value::as_u64);
            let page = page.and_then(|page| self.state.pages.get(usize::try_from(page).ok()?));
            Recording {
                page: page.map(|page| page.id),
                details,
            }
        });
        self.recordings = recordings.collect();
    }

    // History

    pub fn can_undo(&self) -> bool {
        !self.undo.is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo.is_empty()
    }

    /// Returns the page that changed, or `current` if all of them did.
    pub fn undo(&mut self, current: usize) -> Option<usize> {
        let state = self.undo.pop()?;
        let before = std::mem::replace(&mut self.state, state);
        let page = self.review(&before);
        self.redo.push(before);
        self.is_erasing = false;
        Some(page.unwrap_or(current))
    }

    /// Returns the page that changed, or `current` if all of them did.
    pub fn redo(&mut self, current: usize) -> Option<usize> {
        let state = self.redo.pop()?;
        let before = std::mem::replace(&mut self.state, state);
        let page = self.review(&before);
        self.undo.push(before);
        self.is_erasing = false;
        Some(page.unwrap_or(current))
    }

    /// The contents for an `.sbn2` file. The note opens at `current_page`.
    pub fn write(&self, current_page: usize) -> Result<Vec<u8>, Error> {
        let mut document = self.note.document.clone();
        let paper = self.paper();
        document.set("ni", note::write_integer(self.next_image_id));
        document.set(
            "b",
            paper
                .color
                .map_or(Value::Null, |color| note::write_integer(color.into())),
        );
        document.set("p", Value::String(paper.pattern.clone().into()));
        document.set("l", note::write_integer(paper.line_height));
        document.set("lt", note::write_integer(paper.line_thickness));
        document.set("c", note::write_integer(current_page as i64));
        if !self.recordings.is_empty() {
            document.set(note::RECORDINGS, note::from_json(self.recordings()));
        }
        let pages = self.state.pages.iter().map(|page| Page {
            size: page.size,
            strokes: page.items.iter().map(|item| item.stroke.clone()).collect(),
            document: page.document.clone(),
        });
        let note = Note {
            version: self.note.version,
            pages: pages.collect(),
            inline_assets: Vec::new(),
            document,
        };
        note.write()
    }

    /// The numbers of the files of the images on the pages and of the recordings.
    pub fn used_assets(&self) -> Vec<i64> {
        let pages = self.state.pages.iter();
        let images = pages.flat_map(|page| page.images().chain(background(page)));
        let mut assets: Vec<_> = images
            .filter_map(|image| image.get("a").and_then(Value::as_i64))
            .chain(self.cover_image())
            .chain(self.recording_files())
            .collect();
        assets.sort_unstable();
        assets.dedup();
        assets
    }

    /// Makes a change that can be undone.
    fn edit(&mut self, change: impl FnOnce(&mut State)) {
        let before = self.state.clone();
        change(&mut self.state);
        self.is_erasing = false;
        self.commit(before, false);
    }

    fn commit(&mut self, before: State, is_same_edit: bool) {
        self.keep_blank_page();
        self.review(&before);
        self.redo.clear();
        if !is_same_edit || self.undo.is_empty() {
            self.undo.push(before);
            if self.undo.len() > MAX_HISTORY {
                self.undo.remove(0);
            }
        }
    }

    /// Updates the revisions, and returns the first page that changed. It's
    /// `None` if only the paper did.
    fn review(&mut self, before: &State) -> Option<usize> {
        let is_new_paper = !Arc::ptr_eq(&before.paper, &self.state.paper);
        let mut first = None;
        self.revisions
            .resize(self.page_count().max(self.revisions.len()), 0);
        for (index, revision) in self.revisions.iter_mut().enumerate() {
            let is_same = match (before.pages.get(index), self.state.pages.get(index)) {
                (Some(before), Some(now)) => Arc::ptr_eq(before, now),
                (before, now) => before.is_none() && now.is_none(),
            };
            if !is_same || is_new_paper {
                *revision += 1;
            }
            if !is_same && first.is_none() {
                first = Some(index.min(self.state.pages.len() - 1));
            }
        }
        first
    }

    /// There is always an empty page to continue on.
    fn keep_blank_page(&mut self) {
        let last = self.state.pages.last();
        if last.is_none_or(|page| !page.is_empty()) {
            let size = last.map_or(DEFAULT_PAGE_SIZE, |page| page.size);
            self.state.pages.push(blank_page(size));
        }
    }

    /// Every image needs its own id, and in some old notes they don't.
    fn identify_images(&mut self) {
        let highest = self.state.pages.iter().flat_map(|page| page.images());
        let highest = highest.filter_map(image_id).max().unwrap_or(-1);
        let next = self.note.document.get("ni").and_then(Value::as_i64);
        self.next_image_id = next.unwrap_or(0).max(highest + 1);
        let mut found = std::collections::HashSet::new();
        for index in 0..self.page_count() {
            let page = Arc::clone(&self.state.pages[index]);
            let is_new = |image| image_id(image).is_some_and(|id| id >= 0 && found.insert(id));
            if page.images().all(is_new) {
                continue;
            }
            let mut page = EditorPage::clone(&page);
            for image in page.images_mut() {
                if let Value::Document(image) = image {
                    self.identify(image);
                    found.extend(image_id(image));
                }
            }
            self.state.pages[index] = Arc::new(page);
        }
    }

    fn identify(&mut self, image: &mut Document) -> i64 {
        let id = self.next_image_id;
        self.next_image_id += 1;
        image.set("id", note::write_integer(id));
        id
    }
}

impl State {
    /// Every page follows the template, also the ones without a pattern of their own.
    fn has_only_templates(&self) -> bool {
        let is_journal = |page: &Arc<EditorPage>| page.pattern().is_some_and(is_journal);
        is_template(&self.paper.pattern) || self.pages.iter().any(is_journal)
    }

    /// Gives the usual shape to the pages that got a template.
    fn shape_templates(&mut self) {
        let is_template = self.has_only_templates();
        for page in &mut self.pages {
            if background(page).is_some() || !is_template && !page.is_template() {
                continue;
            }
            let height = page.template_height(self.paper.line_height);
            if height != page.size.y {
                Arc::make_mut(page).size.y = height;
            }
        }
    }

    fn page(&mut self, index: usize) -> &mut EditorPage {
        Arc::make_mut(&mut self.pages[index])
    }
}

impl EditorPage {
    fn images_mut_if(
        &mut self,
        selection: &Selection,
    ) -> impl Iterator<Item = &mut Document<'static>> {
        let images = if selection.images.is_empty() {
            &mut []
        } else {
            self.images_mut().as_mut_slice()
        };
        images
            .iter_mut()
            .filter(|image| is_selected(image, selection))
            .filter_map(|image| match image {
                Value::Document(image) => Some(image),
                _ => None,
            })
    }
}

fn new_item(next_id: &mut i64, mut stroke: Stroke) -> Item {
    *next_id += 1;
    Item {
        id: *next_id,
        outline: stroke.outline(),
        stroke,
    }
}

fn new_page_id() -> u64 {
    static LAST: AtomicU64 = AtomicU64::new(0);
    LAST.fetch_add(1, Ordering::Relaxed)
}

fn blank_page(size: Vec2) -> Arc<EditorPage> {
    Arc::new(EditorPage {
        id: new_page_id(),
        size,
        items: Vec::new(),
        document: Document::default(),
    })
}

fn background(page: &EditorPage) -> Option<&Document<'static>> {
    page.document.get("b")?.as_document()
}

/// About as big as the other pages, with the proportions of `size`.
fn normal_page_size(size: Vec2) -> Vec2 {
    let area = size.x * size.y;
    if area <= 0.0 || !area.is_finite() {
        return DEFAULT_PAGE_SIZE;
    }
    size * (DEFAULT_PAGE_SIZE.x * DEFAULT_PAGE_SIZE.y / area).sqrt()
}

fn image_id(image: &Document) -> Option<i64> {
    image.get("id")?.as_i64()
}

fn is_selected(image: &Value, selection: &Selection) -> bool {
    let id = image.as_document().and_then(image_id);
    id.is_some_and(|id| selection.images.contains(&id))
}

/// The top left and bottom right corners.
fn image_bounds(image: &Document) -> (Vec2, Vec2) {
    let number = |key| image.get(key).and_then(Value::as_f64).unwrap_or(0.0);
    let from = Vec2::new(number("x"), number("y"));
    (from, from + Vec2::new(number("w"), number("h")))
}

fn set_image_bounds(image: &mut Document, from: Vec2, size: Vec2) {
    image.set("x", Value::Double(from.x));
    image.set("y", Value::Double(from.y));
    image.set("w", Value::Double(size.x));
    image.set("h", Value::Double(size.y));
}

fn transform_image(image: &mut Document, scale: f64, offset: Vec2) {
    let (from, to) = image_bounds(image);
    set_image_bounds(image, from * scale + offset, (to - from) * scale);
}

/// For a background without a position of its own.
fn fit_on_page(image: &mut Document, page: Vec2) {
    let (from, to) = image_bounds(image);
    let size = to - from;
    if size.x > 0.0 && size.y > 0.0 {
        return;
    }
    let number = |key| image.get(key).and_then(Value::as_f64).unwrap_or(0.0);
    let natural = Vec2::new(number("nw"), number("nh"));
    let size = if natural.x > 0.0 && natural.y > 0.0 {
        natural * (page.x / natural.x).min(page.y / natural.y).min(1.0)
    } else {
        page
    };
    set_image_bounds(image, Vec2::new(0.0, 0.0), size);
}

/// Points spread over an image.
fn grid((from, to): (Vec2, Vec2)) -> Vec<Vec2> {
    const STEPS: u32 = 8;
    let at = |a: f64, b: f64, step: u32| a + (b - a) * (f64::from(step) + 0.5) / f64::from(STEPS);
    (0..STEPS)
        .flat_map(|y| (0..STEPS).map(move |x| (x, y)))
        .map(|(x, y)| Vec2::new(at(from.x, to.x, x), at(from.y, to.y, y)))
        .collect()
}

/// Whether a closed line goes around `point`.
fn is_inside(point: Vec2, line: &[Vec2]) -> bool {
    let ends = line.iter().zip(line.iter().cycle().skip(1));
    let mut turns = 0;
    for (a, b) in ends {
        let side = (b.x - a.x) * (point.y - a.y) - (point.x - a.x) * (b.y - a.y);
        if a.y <= point.y && b.y > point.y && side > 0.0 {
            turns += 1;
        } else if a.y > point.y && b.y <= point.y && side < 0.0 {
            turns -= 1;
        }
    }
    turns != 0
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::freehand::InputPoint;
    use crate::note::Shape;
    use serde_json::json;

    fn line(pen: Pen, y: f64) -> Stroke {
        let mut stroke = Stroke::new(pen, 0xff00_0000, 5.0);
        for x in 0..20 {
            stroke.add_point(Vec2::new(f64::from(x) * 20.0, y), Some(0.5));
        }
        stroke
    }

    fn ids(editor: &Editor) -> Vec<i64> {
        editor.items(0).iter().map(|item| item.id).collect()
    }

    #[test]
    fn highlighter_goes_below() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        editor.add(0, line(Pen::Highlighter, 100.0));
        editor.add(0, line(Pen::Fountain, 200.0));
        assert_eq!(ids(&editor), [2, 1, 3]);
    }

    #[test]
    fn undo_and_redo_restore_the_order() {
        let mut editor = Editor::new(Note::new());
        for y in 1..=5 {
            editor.add(0, line(Pen::Fountain, f64::from(y) * 100.0));
        }
        assert!(editor.erase(0, Vec2::new(105.0, 200.0), 10.0));
        assert!(editor.erase(0, Vec2::new(105.0, 400.0), 10.0));
        assert!(!editor.erase(0, Vec2::new(105.0, 250.0), 10.0));
        editor.finish_erasing();
        assert_eq!(ids(&editor), [1, 3, 5]);

        assert_eq!(editor.undo(0), Some(0));
        assert_eq!(ids(&editor), [1, 2, 3, 4, 5]);
        editor.undo(0);
        assert_eq!(ids(&editor), [1, 2, 3, 4]);
        editor.redo(0);
        editor.redo(0);
        assert_eq!(ids(&editor), [1, 3, 5]);
        assert_eq!(editor.redo(0), None);
    }

    #[test]
    fn a_blank_page_follows_the_last_one_used() {
        let mut editor = Editor::new(Note::new());
        assert_eq!(editor.page_count(), 1);
        editor.add(0, line(Pen::Fountain, 100.0));
        assert_eq!(editor.page_count(), 2);
        editor.add(7, line(Pen::Fountain, 100.0));
        assert_eq!(editor.page_count(), 2);
    }

    #[test]
    fn margin_notes_are_saved_and_can_be_undone() {
        let mut editor = Editor::new(Note::new());
        let notes = serde_json::json!([{"t": "explain", "c": "Hola", "x": 1.5}]);
        editor.set_margin_notes(0, notes.clone());
        assert_eq!(editor.page_count(), 2);
        let bytes = editor.write(0).unwrap();
        let again = Editor::new(Note::read(&bytes).unwrap().into_owned());
        assert_eq!(again.content(0)["mn"], notes);

        assert_eq!(editor.undo(0), Some(0));
        assert!(editor.content(0).get("mn").is_none());
        editor.redo(0);
        editor.set_margin_notes(0, serde_json::json!([]));
        assert!(editor.content(0).get("mn").is_none());
    }

    #[test]
    fn titles_go_with_their_page() {
        let mut editor = Editor::new(Note::new());
        editor.set_heading(0, Some(json!({"n": "Tema 1", "l": 0})));
        assert_eq!(editor.page_count(), 2);
        editor.set_heading(1, Some(json!({"n": "Células", "l": 1})));
        editor.set_heading(9, Some(json!({"n": "Nowhere", "l": 0})));
        let both = json!([{"n": "Tema 1", "l": 0, "p": 0}, {"n": "Células", "l": 1, "p": 1}]);
        assert_eq!(editor.headings(), both);

        let bytes = editor.write(0).unwrap();
        let mut editor = Editor::new(Note::read(&bytes).unwrap().into_owned());
        assert_eq!(editor.headings(), both);

        editor.insert_page(0, false);
        editor.move_page(2, 0);
        let moved = json!([{"n": "Células", "l": 1, "p": 0}, {"n": "Tema 1", "l": 0, "p": 2}]);
        assert_eq!(editor.headings(), moved);
        editor.duplicate_page(2);
        editor.clear_page(0);
        assert_eq!(editor.headings(), moved);

        editor.set_heading(2, None);
        editor.delete_page(0);
        assert_eq!(editor.headings(), json!([]));
        editor.undo(0);
        editor.undo(0);
        assert_eq!(editor.headings(), moved);
    }

    #[test]
    fn a_page_can_have_its_own_pattern() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        editor.set_page_pattern(0, Some("monthly".into()));
        editor.set_page_pattern(9, Some("monthly".into()));
        let bytes = editor.write(0).unwrap();
        let mut editor = Editor::new(Note::read(&bytes).unwrap().into_owned());
        let pattern = |editor: &Editor, page| editor.content(page)["pattern"].clone();
        assert_eq!(pattern(&editor, 0), "monthly");
        assert!(editor.content(1).get("pattern").is_none());

        // It goes with the page, also when it's empty
        editor.clear_page(0);
        editor.insert_page(0, false);
        assert!(editor.content(0).get("pattern").is_none());
        assert_eq!(pattern(&editor, 1), "monthly");

        editor.set_page_pattern(1, None);
        assert!(editor.content(1).get("pattern").is_none());
        editor.undo(0);
        assert_eq!(pattern(&editor, 1), "monthly");
    }

    #[test]
    fn recordings_go_with_their_page() {
        let mut editor = Editor::new(Note::new());
        editor.insert_page(0, false);
        editor.add(0, line(Pen::Pencil, 100.0));
        let recording = json!({"a": 2, "n": "Clase", "d": 61_000, "t": 1_798_000_000_000_i64});
        let on_page = |page: usize| {
            let mut recording = recording.clone();
            recording["p"] = page.into();
            json!([recording])
        };
        editor.set_recordings(on_page(0));
        // It isn't undone with what is on the page
        editor.undo(0);
        assert_eq!(editor.recordings(), on_page(0));
        editor.redo(0);
        editor.insert_page(0, false);
        editor.duplicate_page(1);
        editor.clear_page(1);
        assert_eq!(editor.recordings(), on_page(1));

        let bytes = editor.write(0).unwrap();
        let note = Note::read(&bytes).unwrap().into_owned();
        // The apps that don't know about recordings don't save this version
        assert_eq!(note.version, note::RECORDINGS_VERSION);
        assert!(!note.is_too_new());
        assert!(note.write().unwrap() == bytes);
        let mut again = Editor::new(note);
        assert_eq!(again.recordings(), on_page(1));
        assert_eq!(again.used_assets(), [2]);

        // Without its page, it's still in the note
        again.delete_page(1);
        assert_eq!(again.recordings(), json!([recording]));
        assert_eq!(again.used_assets(), [2]);
        again.undo(0);
        assert_eq!(again.recordings(), on_page(1));

        again.set_recordings(json!([]));
        assert!(again.used_assets().is_empty());
        let bytes = again.write(0).unwrap();
        let note = Note::read(&bytes).unwrap();
        assert_eq!(note.version, note::SBN_VERSION);
        assert!(note.document.get("audio").is_none());
    }

    #[test]
    fn a_saved_note_opens_the_same() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Pencil, 100.0));
        editor.add(1, line(Pen::Ballpoint, 300.0));
        let bytes = editor.write(1).unwrap();

        let note = Note::read(&bytes).unwrap().into_owned();
        assert_eq!(note.document.get("c"), Some(&Value::Int32(1)));
        let again = Editor::new(note);
        assert_eq!(again.page_count(), 3);
        assert_eq!(again.items(0)[0].stroke.pen, Pen::Pencil);
        assert_eq!(again.write(1).unwrap(), bytes);
    }

    fn lasso(from: f64, to: f64) -> [Vec2; 4] {
        [(from, from), (to, from), (to, to), (from, to)].map(|(x, y)| Vec2::new(x, y))
    }

    fn first_point(editor: &Editor, page: usize) -> InputPoint {
        match &editor.items(page)[0].stroke.shape {
            Shape::Freehand(points) => points[0],
            shape => panic!("{shape:?}"),
        }
    }

    fn image(asset: i64) -> serde_json::Value {
        json!({"e": ".png", "x": 100.0, "y": 100.0, "w": 200.0, "h": 100.0, "a": asset})
    }

    #[test]
    fn the_lasso_selects_what_is_mostly_inside() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        editor.add(0, line(Pen::Fountain, 700.0));
        editor.add_image(0, image(0)).unwrap();
        let selection = editor.select(0, &lasso(-10.0, 500.0));
        assert_eq!(selection.strokes, [1]);
        assert_eq!(selection.images, [0]);
        assert!(editor.select(0, &lasso(-10.0, 200.0)).is_empty());
        let nearby = Vec2::new(150.0, 150.0);
        assert_eq!(editor.select_at(0, nearby, 5.0).images, [0]);
    }

    #[test]
    fn inverting_an_image_can_be_told_apart_from_the_old_default() {
        let mut editor = Editor::new(Note::new());
        let id = editor.add_image(0, image(0)).unwrap().images[0];
        assert!(editor.content(0)["i"][0].get("inv").is_none());
        editor.set_invertible(0, id, true);
        assert_eq!(editor.content(0)["i"][0]["inv"], true);
        editor.set_invertible(0, id, false);
        assert_eq!(editor.content(0)["i"][0]["inv"], false);
        assert_eq!(editor.content(0)["i"][0]["v"], false);
    }

    #[test]
    fn a_selection_moves_to_another_page_and_back() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        editor.add_image(0, image(0)).unwrap();
        let selection = editor.select(0, &lasso(-10.0, 500.0));
        let moved = editor.transform(0, &selection, 1, 2.0, Vec2::new(10.0, 20.0));
        assert!(editor.items(0).is_empty());
        assert_eq!(editor.items(1)[0].id, moved.strokes[0]);
        assert_eq!(first_point(&editor, 1).position, Vec2::new(10.0, 220.0));
        assert_eq!(editor.content(1)["i"][0]["w"], 400.0);
        assert_eq!(editor.page_count(), 3);
        let (from, to) = editor.selection_bounds(1, &moved).unwrap();
        assert!(from.x < 10.0 && to.y >= 420.0);

        assert_eq!(editor.undo(1), Some(0));
        assert_eq!(first_point(&editor, 0).position, Vec2::new(0.0, 100.0));
        assert_eq!(editor.content(0)["i"][0]["w"], 200.0);
        assert_eq!(editor.page_count(), 2);
    }

    #[test]
    fn what_is_copied_can_be_pasted_in_another_note() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Pencil, 100.0));
        editor.add_image(0, image(3)).unwrap();
        let copy = editor.copy(0, &editor.select(0, &lasso(-10.0, 500.0)));

        let mut other = Editor::new(Note::new());
        let offset = Vec2::new(5.0, 5.0);
        let pasted = other.paste(0, &copy, offset, |asset| asset + 1).unwrap();
        assert_eq!(pasted.strokes.len(), 1);
        assert_eq!(other.items(0)[0].stroke.pen, Pen::Pencil);
        assert_eq!(first_point(&other, 0).position, Vec2::new(5.0, 105.0));
        assert_eq!(other.content(0)["i"][0]["a"], 4);
        assert_eq!(other.used_assets(), [4]);
        other.undo(0);
        assert!(other.items(0).is_empty());
        assert!(other.used_assets().is_empty());
    }

    #[test]
    fn remembers_the_cover() {
        let mut editor = Editor::new(Note::new());
        assert_eq!(editor.cover(), None);
        editor.set_cover(Some(r#"{"d":"Photo","a":3}"#.into()));
        let bytes = editor.write(0).unwrap();
        let mut editor = Editor::new(Note::read(&bytes).unwrap().into_owned());
        assert_eq!(editor.cover(), Some(r#"{"d":"Photo","a":3}"#));
        assert_eq!(editor.used_assets(), [3]);
        editor.set_cover(None);
        assert_eq!(editor.cover(), None);
        assert!(editor.used_assets().is_empty());
    }

    #[test]
    fn a_new_color_keeps_the_highlighter_transparent() {
        let mut editor = Editor::new(Note::new());
        let mut stroke = line(Pen::Highlighter, 100.0);
        stroke.color = 0x64ff_ff00;
        editor.add(0, stroke);
        let selection = editor.select(0, &lasso(-50.0, 500.0));
        let selection = editor.recolor(0, &selection, 0xff00_00ff);
        assert_eq!(editor.items(0)[0].stroke.color, 0x6400_00ff);
        editor.delete(0, &selection);
        assert!(editor.items(0).is_empty());
    }

    #[test]
    fn paper_fills_a_taller_screen() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        editor.add(1, line(Pen::Fountain, 100.0));
        let revision = editor.revision(0);
        editor.fill_height(1.8);
        assert_eq!(editor.page_size(0), Some(Vec2::new(1000.0, 1800.0)));
        assert!(editor.revision(0) > revision);

        // Never shorter, so that nothing is left out
        editor.fill_height(0.7);
        assert_eq!(editor.page_size(0), Some(Vec2::new(1000.0, 1800.0)));

        // Undoing goes to the page that changed, which stays as tall
        assert_eq!(editor.undo(0), Some(1));
        assert_eq!(editor.page_size(1), Some(Vec2::new(1000.0, 1800.0)));

        let bytes = editor.write(0).unwrap();
        let saved = Editor::new(Note::read(&bytes).unwrap().into_owned());
        assert_eq!(saved.page_size(0), Some(Vec2::new(1000.0, 1800.0)));
    }

    #[test]
    fn a_board_has_the_shape_of_the_screen() {
        let mut editor = Editor::new(Note::new());
        editor.fit_screen(0.625, 0.0);
        assert_eq!(editor.page_size(0), Some(Vec2::new(1600.0, 1000.0)));

        // Turning the screen back and forth doesn't make it grow
        editor.add(0, line(Pen::Fountain, 100.0));
        for _ in 0..3 {
            editor.fit_screen(1.6, 0.0);
            assert_eq!(editor.page_size(0), Some(Vec2::new(1000.0, 1600.0)));
            editor.fit_screen(0.625, 0.0);
            assert_eq!(editor.page_size(0), Some(Vec2::new(1600.0, 1000.0)));
        }

        // What is on it is never left out, also after undoing
        editor.add(0, line(Pen::Fountain, 1500.0));
        editor.undo(0);
        editor.fit_screen(0.625, 0.0);
        let size = editor.page_size(0).unwrap();
        assert!(size.y >= 1500.0 && (size.y / size.x - 0.625).abs() < 1e-9);
        editor.redo(0);
        assert_eq!(editor.page_size(0), Some(size));

        editor.fit_screen(0.5, 3000.0);
        assert_eq!(editor.page_size(0), Some(Vec2::new(6000.0, 3000.0)));

        // Also with a template
        let mut editor = Editor::new(Note::new());
        editor.fit_screen(0.625, 0.0);
        editor.set_page_pattern(0, Some("franklin".into()));
        editor.fit_screen(0.625, 0.0);
        assert_eq!(editor.page_size(0), Some(Vec2::new(1600.0, 1000.0)));
    }

    #[test]
    fn templates_keep_the_shape_of_a_sheet() {
        let usual = Some(DEFAULT_PAGE_SIZE);
        let tall = Some(Vec2::new(1000.0, 2000.0));

        // Only the page that has it
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        editor.set_page_pattern(0, Some("franklin".into()));
        editor.fill_height(2.0);
        assert_eq!([editor.page_size(0), editor.page_size(1)], [usual, tall]);

        // Every page of a journal
        editor.set_page_pattern(0, Some("bullet-index".into()));
        editor.fill_height(2.0);
        assert_eq!([editor.page_size(0), editor.page_size(1)], [usual, usual]);
    }

    #[test]
    fn a_taller_template_gets_its_shape_back() {
        let mut editor = Editor::new(Note::new());
        let text = serde_json::json!([{"insert": "Franklin\n"}]);
        editor.set_text(0, text, false);
        editor.add(1, line(Pen::Fountain, 1900.0));
        let long = serde_json::json!([{"insert": "a\n".repeat(40)}]);
        editor.set_text(2, long, false);
        editor.fill_height(2.0);
        let paper = Paper {
            pattern: "franklin".into(),
            ..editor.paper().clone()
        };
        editor.set_paper(paper);
        let heights: Vec<_> = (0..4)
            .map(|page| editor.page_size(page).unwrap().y)
            .collect();
        // What is written below stays on its page
        assert_eq!(heights, [1400.0, 2000.0, 2000.0, 1400.0]);
        editor.fill_height(2.0);
        assert_eq!(editor.page_size(0), Some(DEFAULT_PAGE_SIZE));
        editor.undo(0);
        assert_eq!(editor.page_size(0), Some(Vec2::new(1000.0, 2000.0)));
    }

    #[test]
    fn a_document_keeps_its_shape() {
        let mut editor = Editor::new(Note::new());
        let size = Vec2::new(1000.0, 1400.0);
        editor.insert_pdf(0, &[PdfPage { index: 0, size }]);
        let before = editor.page_size(0);
        editor.fill_height(2.0);
        editor.fit_screen(0.5, 0.0);
        assert_eq!(editor.page_size(0), before);
    }

    #[test]
    fn pages_can_be_arranged() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        editor.duplicate_page(0);
        editor.add(1, line(Pen::Fountain, 200.0));
        assert_eq!(editor.page_count(), 3);
        editor.move_page(1, 0);
        assert_eq!(editor.items(0).len(), 2);
        editor.insert_page(1, false);
        assert!(editor.items(1).is_empty());
        editor.delete_page(0);
        editor.clear_page(1);
        assert!((0..editor.page_count()).all(|page| editor.items(page).is_empty()));
        while editor.can_undo() {
            editor.undo(0);
        }
        assert_eq!(editor.page_count(), 1);
    }

    #[test]
    fn a_pdf_goes_before_the_blank_page() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        let pages = [0, 1].map(|index| PdfPage {
            index,
            size: Vec2::new(595.0, 842.0),
        });
        assert_eq!(editor.insert_pdf(7, &pages), 1);
        assert_eq!(editor.page_count(), 4);
        assert_eq!(editor.content(2)["b"]["pdfi"], 1);
        let size = editor.page_size(2).unwrap();
        assert!((size.x * size.y - 1_400_000.0).abs() < 1.0);
        assert_eq!(editor.used_assets(), [7]);

        editor.set_background_image(1, None);
        assert_eq!(editor.content(1)["b"], serde_json::Value::Null);
        let id = editor.content(1)["i"][0]["id"].as_i64();
        editor.set_background_image(1, id);
        assert_eq!(editor.content(1)["b"]["a"], 7);

        // Saved images know their page
        editor.move_page(2, 0);
        let bytes = editor.write(0).unwrap();
        let note = Note::read(&bytes).unwrap().into_owned();
        assert_eq!(Editor::new(note).content(0)["b"]["i"], 0);
    }

    #[test]
    fn typing_is_undone_together() {
        let mut editor = Editor::new(Note::new());
        editor.set_text(0, json!([{"insert": "H\n"}]), false);
        editor.set_text(0, json!([{"insert": "Hi\n"}]), true);
        assert_eq!(editor.page_count(), 2);
        assert_eq!(editor.content(0)["q"][0]["insert"], "Hi\n");
        assert_eq!(editor.undo(0), Some(0));
        assert_eq!(editor.content(0)["q"], serde_json::Value::Null);
        assert!(!editor.can_undo());
    }

    #[test]
    fn handwriting_that_becomes_text_is_undone_together() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        let pages = editor.page_count();
        let selection = Selection {
            strokes: editor.items(0).iter().map(|item| item.id).collect(),
            images: Vec::new(),
        };
        editor.delete(0, &selection);
        editor.set_text(0, json!([{"insert": "Hi\n"}]), true);
        editor.insert_page(1, true);
        editor.set_text(1, json!([{"insert": "there\n"}]), true);
        assert!(editor.items(0).is_empty());
        assert_eq!(editor.undo(0), Some(0));
        assert_eq!(editor.items(0).len(), 1);
        assert_eq!(editor.content(0)["q"], serde_json::Value::Null);
        assert_eq!(editor.page_count(), pages);
        assert_eq!(editor.redo(0), Some(0));
        assert_eq!(editor.content(1)["q"][0]["insert"], "there\n");
    }

    #[test]
    fn new_paper_changes_every_page() {
        let mut editor = Editor::new(Note::new());
        editor.add(0, line(Pen::Fountain, 100.0));
        let revisions = [editor.revision(0), editor.revision(1)];
        let paper = Paper {
            pattern: "grid".to_owned(),
            color: Some(0xffff_ffff),
            ..editor.paper().clone()
        };
        editor.set_paper(paper.clone());
        assert!(editor.revision(0) > revisions[0] && editor.revision(1) > revisions[1]);
        let note = Note::read(&editor.write(0).unwrap()).unwrap().into_owned();
        assert_eq!(*Editor::new(note).paper(), paper);
        assert_eq!(editor.undo(1), Some(1));
        assert_eq!(editor.paper().pattern, "");
    }

    #[test]
    fn images_without_an_id_get_one() {
        let mut note = Note::new();
        let page = json!({"i": [image(0), image(1)], "b": null});
        let Value::Document(page) = note::from_json(page) else {
            unreachable!()
        };
        note.pages[0].document = page;
        let editor = Editor::new(note);
        let content = editor.content(0);
        assert_ne!(content["i"][0]["id"], content["i"][1]["id"]);
    }
}
