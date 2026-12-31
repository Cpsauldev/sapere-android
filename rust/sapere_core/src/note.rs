//! Notes in the `.sbn2` format, and in the older `.sbn`, which is JSON.
//!
//! Only the pen strokes have types. Images and typed text are described as
//! JSON by [`describe_content`].

use std::borrow::Cow;
use std::fmt;

use base64::prelude::{BASE64_STANDARD, Engine as _};
use serde_json::json;

use crate::bson::{self, Document, Value};
use crate::freehand::{self, End, InputPoint, StrokeOptions, Taper, Vec2};

/// The file version that the app writes, except for notes with recordings.
pub const SBN_VERSION: i64 = 19;

/// The version of the notes that have [`RECORDINGS`]. The apps that don't know
/// about them only let people read these notes. Otherwise they would delete
/// the files, because no image uses them.
pub const RECORDINGS_VERSION: i64 = 20;

/// The recordings of a note. Another app could use the same version for
/// something else, but not with this name.
pub(crate) const RECORDINGS: &str = "audio";

/// Until this version, notes could have redundant points.
const FIRST_REDUCED_VERSION: i64 = 12;

/// Old notes name a page for each stroke. Keeps a damaged number from
/// creating pages until the memory runs out.
const MAX_OLD_PAGES: usize = 10_000;

pub const DEFAULT_PAGE_SIZE: Vec2 = Vec2::new(1000.0, 1400.0);
const DEFAULT_COLOR: u32 = 0xff00_0000;

/// Points closer than this fraction of the stroke's size are redundant.
const REDUNDANT_DISTANCE: f64 = 0.1;

#[derive(Clone, Debug, PartialEq)]
pub enum Error {
    Bson(bson::Error),
    /// A field has a different type than expected.
    BadField(&'static str),
    Json(String),
    /// A newer app saved the note, so saving it here could lose data.
    TooNew(i64),
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Error::Bson(error) => error.fmt(f),
            Error::BadField(name) => write!(f, "field `{name}` has the wrong type"),
            Error::Json(error) => write!(f, "{error}"),
            Error::TooNew(version) => write!(f, "file version {version} is too new to save"),
        }
    }
}

impl std::error::Error for Error {}

impl From<bson::Error> for Error {
    fn from(error: bson::Error) -> Self {
        Error::Bson(error)
    }
}

/// Pens in drawing order: the highlighter is always below the rest.
///
/// The app sorts by the ids in the file, so this is their order as text.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub enum Pen {
    Highlighter,
    Laser,
    Pencil,
    Shape,
    Ballpoint,
    Fountain,
}

impl Pen {
    /// `None` for tools that don't leave strokes.
    fn from_id(id: &str) -> Option<Self> {
        Some(match id {
            "Highlighter" => Pen::Highlighter,
            // "Pen" is from before there were several pens
            "fountainPen" | "Pen" => Pen::Fountain,
            "ballpointPen" => Pen::Ballpoint,
            "Pencil" => Pen::Pencil,
            "ShapePen" => Pen::Shape,
            "LaserPointer" => Pen::Laser,
            _ => return None,
        })
    }

    fn id(self) -> &'static str {
        match self {
            Pen::Highlighter => "Highlighter",
            Pen::Laser => "LaserPointer",
            Pen::Pencil => "Pencil",
            Pen::Shape => "ShapePen",
            Pen::Ballpoint => "ballpointPen",
            Pen::Fountain => "fountainPen",
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub enum Shape {
    Freehand(Vec<InputPoint>),
    Circle { center: Vec2, radius: f64 },
    Rectangle { top_left: Vec2, size: Vec2 },
}

#[derive(Clone, Debug, PartialEq)]
pub struct Stroke {
    pub shape: Shape,
    pub pen: Pen,
    /// ARGB.
    pub color: u32,
    pub pressure_enabled: bool,
    pub options: StrokeOptions,
}

impl Stroke {
    /// A stroke that is about to be drawn.
    pub fn new(pen: Pen, color: u32, size: f64) -> Self {
        let mut options = StrokeOptions {
            size,
            ..StrokeOptions::default()
        };
        match pen {
            Pen::Shape => options.streamline = 0.0,
            Pen::Pencil => {
                options.streamline = 0.1;
                options.start.taper = Taper::Length(1.0);
                options.end.taper = Taper::Length(1.0);
            }
            _ => {}
        }
        Self {
            shape: Shape::Freehand(Vec::new()),
            pen,
            color,
            pressure_enabled: matches!(pen, Pen::Fountain | Pen::Pencil),
            options,
        }
    }

    /// `pressure` is `None` for a finger or a pen that doesn't measure it.
    pub fn add_point(&mut self, position: Vec2, pressure: Option<f64>) {
        let pressure = pressure.filter(|_| self.pressure_enabled);
        if pressure.is_some() {
            self.options.simulate_pressure = false;
        }
        if let Shape::Freehand(points) = &mut self.shape {
            points.push(InputPoint { position, pressure });
        }
    }

    /// Strokes with a lower value are below. Highlighters are grouped by
    /// color, so that overlaps blend correctly.
    pub fn drawing_order(&self) -> impl Ord + use<> {
        let color = (self.pen == Pen::Highlighter).then_some(self.color);
        (self.pen, color)
    }

    /// Whether the painted stroke is within `reach` of `position`.
    pub fn touches(&self, position: Vec2, reach: f64) -> bool {
        let reach = reach + self.options.size / 2.0;
        let is_near = |line: &[Vec2]| match line {
            [] => false,
            [point] => point.distance_squared(position) <= reach * reach,
            line => line
                .windows(2)
                .any(|ends| distance_to_segment(position, ends[0], ends[1]) <= reach),
        };
        match &self.shape {
            Shape::Freehand(points) => {
                let line: Vec<_> = points.iter().map(|point| point.position).collect();
                is_near(&line)
            }
            Shape::Circle { center, radius } => {
                (center.distance_squared(position).sqrt() - radius).abs() <= reach
            }
            Shape::Rectangle { top_left, size } => {
                let bottom_right = *top_left + *size;
                is_near(&[
                    *top_left,
                    Vec2::new(bottom_right.x, top_left.y),
                    bottom_right,
                    Vec2::new(top_left.x, bottom_right.y),
                    *top_left,
                ])
            }
        }
    }

    /// Resizes the stroke from the page's top left corner, and moves it.
    pub fn transform(&mut self, scale: f64, offset: Vec2) {
        let transform = |position: Vec2| position * scale + offset;
        match &mut self.shape {
            Shape::Freehand(points) => {
                for point in points {
                    point.position = transform(point.position);
                }
            }
            Shape::Circle { center, radius } => {
                *center = transform(*center);
                *radius *= scale;
            }
            Shape::Rectangle { top_left, size } => {
                *top_left = transform(*top_left);
                *size = *size * scale;
            }
        }
        self.options.size *= scale;
    }

    pub(crate) fn from_document(json: &Document) -> Result<Self, Error> {
        let shape = match text(json, "shape")? {
            Some("circle") => Shape::Circle {
                center: Vec2::new(number(json, "cx", 0.0)?, number(json, "cy", 0.0)?),
                radius: number(json, "r", 0.0)?,
            },
            Some("rect") => Shape::Rectangle {
                top_left: Vec2::new(number(json, "rl", 0.0)?, number(json, "rt", 0.0)?),
                size: Vec2::new(number(json, "rw", 0.0)?, number(json, "rh", 0.0)?),
            },
            _ => Shape::Freehand(read_points(json)?),
        };

        let is_freehand = matches!(shape, Shape::Freehand(_));
        let fallback = if is_freehand {
            Pen::Fountain
        } else {
            Pen::Shape
        };
        let pen = text(json, "ty")?.and_then(Pen::from_id).unwrap_or(fallback);

        let mut options = read_options(json)?;
        if is_freehand && pen == Pen::Shape {
            // Keeps the corners of drawn shapes sharp
            options.smoothing = 0.0;
            options.streamline = 0.0;
        }

        let color = match json.get("c") {
            None => DEFAULT_COLOR,
            // Saved as a signed or as a larger integer; the low 32 bits count
            Some(value) => value.as_i64().ok_or(Error::BadField("c"))? as u32,
        };

        Ok(Self {
            shape,
            pen,
            color,
            pressure_enabled: boolean(json, "pe", true)?,
            options,
        })
    }

    pub(crate) fn to_document(&self, page: usize) -> Document<'static> {
        let mut json = Document::default();
        let double = Value::Double;
        let page = Value::Int32(page as i32);
        match &self.shape {
            Shape::Freehand(points) => {
                json.set("shape", Value::Null);
                json.set("p", write_points(points));
                json.set("i", page);
                json.set("ty", Value::String(self.pen.id().into()));
            }
            Shape::Circle { center, radius } => {
                json.set("shape", Value::String("circle".into()));
                json.set("i", page);
                json.set("cx", double(center.x));
                json.set("cy", double(center.y));
                json.set("r", double(*radius));
            }
            Shape::Rectangle { top_left, size } => {
                json.set("shape", Value::String("rect".into()));
                json.set("i", page);
                json.set("rl", double(top_left.x));
                json.set("rt", double(top_left.y));
                json.set("rw", double(size.x));
                json.set("rh", double(size.y));
            }
        }
        json.set("pe", Value::Bool(self.pressure_enabled));
        json.set("c", write_color(self.color));
        write_options(&mut json, &self.options);
        json
    }

    /// The outline to paint.
    ///
    /// The first call for a stroke with simulated pressure also stores that
    /// pressure and drops redundant points, as the app has always done.
    pub fn outline(&mut self) -> Vec<Vec2> {
        let points = match &mut self.shape {
            Shape::Freehand(points) => points,
            Shape::Circle { center, radius } => return circle_outline(*center, *radius),
            Shape::Rectangle { top_left, size } => return rectangle_outline(*top_left, *size),
        };

        if !self.pressure_enabled {
            self.options.simulate_pressure = false;
        }
        if !(self.options.simulate_pressure && self.options.is_complete) {
            return freehand::outline(points, &self.options);
        }

        let polygon = freehand::outline_remembering_pressure(points, &self.options);
        self.options.simulate_pressure = false;
        remove_redundant_points(points, self.options.size);
        polygon
    }
}

fn distance_to_segment(point: Vec2, start: Vec2, end: Vec2) -> f64 {
    let along = end - start;
    let length_squared = end.distance_squared(start);
    let nearest = if length_squared == 0.0 {
        start
    } else {
        let offset = point - start;
        let t = (offset.x * along.x + offset.y * along.y) / length_squared;
        start + along * t.clamp(0.0, 1.0)
    };
    point.distance_squared(nearest).sqrt()
}

fn remove_redundant_points(points: &mut Vec<InputPoint>, size: f64) {
    if points.len() <= 3 {
        return;
    }
    points.retain(|point| point.pressure.is_some());

    let min_distance = size * REDUNDANT_DISTANCE;
    let is_close = |a: InputPoint, b: InputPoint| {
        a.position.distance_squared(b.position) < min_distance * min_distance
    };

    let mut kept: Vec<InputPoint> = Vec::with_capacity(points.len());
    for (index, &point) in points.iter().enumerate() {
        let is_redundant = kept
            .last()
            .is_some_and(|previous| is_close(*previous, point))
            && points
                .get(index + 1)
                .is_some_and(|next| is_close(point, *next));
        if !is_redundant {
            kept.push(point);
        }
    }
    *points = kept;
}

fn circle_outline(center: Vec2, radius: f64) -> Vec<Vec2> {
    const POINTS: u32 = 24;
    (0..POINTS)
        .map(|index| {
            let radians = f64::from(index) / f64::from(POINTS) * 2.0 * std::f64::consts::PI;
            Vec2::new(radians.cos(), radians.sin()) * radius + center
        })
        .collect()
}

fn rectangle_outline(top_left: Vec2, size: Vec2) -> Vec<Vec2> {
    const POINTS_PER_SIDE: u32 = 16;
    let Vec2 { x: left, y: top } = top_left;
    let Vec2 {
        x: right,
        y: bottom,
    } = top_left + size;
    let (width, height) = (right - left, bottom - top);
    let along = |length: f64, index: u32| length * f64::from(index) / f64::from(POINTS_PER_SIDE);

    let mut polygon = Vec::with_capacity(4 * POINTS_PER_SIDE as usize);
    polygon.extend((0..POINTS_PER_SIDE).map(|i| Vec2::new(left, top + along(height, i))));
    polygon.extend((0..POINTS_PER_SIDE).map(|i| Vec2::new(left + along(width, i), bottom)));
    polygon.extend((0..POINTS_PER_SIDE).map(|i| Vec2::new(right, bottom - along(height, i))));
    polygon.extend((0..POINTS_PER_SIDE).map(|i| Vec2::new(right - along(width, i), top)));
    polygon
}

#[derive(Clone, Debug, PartialEq)]
pub struct Page<'a> {
    pub size: Vec2,
    /// In drawing order.
    pub strokes: Vec<Stroke>,
    /// Everything else in the file about the page.
    pub document: Document<'a>,
}

impl<'a> Page<'a> {
    pub fn new(size: Vec2) -> Self {
        Self {
            size,
            strokes: Vec::new(),
            document: Document::default(),
        }
    }

    pub(crate) fn read(mut document: Document<'a>) -> Result<Self, Error> {
        let mut strokes = documents(&document, "s")?
            .map(|stroke| Stroke::from_document(stroke?))
            .collect::<Result<Vec<_>, _>>()?;
        strokes.sort_by_key(Stroke::drawing_order);
        document.take("s");

        Ok(Self {
            size: Vec2::new(
                number(&document, "w", DEFAULT_PAGE_SIZE.x)?,
                number(&document, "h", DEFAULT_PAGE_SIZE.y)?,
            ),
            strokes,
            document,
        })
    }

    fn into_document(self, index: usize) -> Document<'a> {
        let mut json = self.document;
        json.set("w", Value::Double(self.size.x));
        json.set("h", Value::Double(self.size.y));
        if self.strokes.is_empty() {
            json.remove("s");
        } else {
            let strokes = self.strokes.iter();
            let strokes = strokes.map(|stroke| Value::Document(stroke.to_document(index)));
            json.set("s", Value::Array(strokes.collect()));
        }
        for image in all_images_mut(&mut json) {
            image.set("i", Value::Int32(index as i32));
        }
        json
    }

    fn into_owned(self) -> Page<'static> {
        Page {
            size: self.size,
            strokes: self.strokes,
            document: self.document.into_owned(),
        }
    }
}

/// The title of a page in the contents of the note, on the page itself so that
/// it goes with it. Its `n` is the text, and its `l` is 1 for a part of the
/// topic before it. The Flutter app doesn't know it.
pub(crate) const HEADING: &str = "toc";

/// The pattern of a page that isn't like the rest of the note. The Flutter app
/// doesn't know it.
pub(crate) const PATTERN: &str = "pattern";

/// Whether a page has images, typed text, notes in the margin, or a title.
pub fn has_other_content(page: &Document) -> bool {
    let is_filled = |key| {
        let list = page.get(key).and_then(Value::as_array);
        list.is_some_and(|list| !list.is_empty())
    };
    is_filled("i")
        || is_filled("q")
        || is_filled("mn")
        || page.get("b").is_some()
        || page.get(HEADING).is_some()
}

/// The images, background image, typed text, margin notes, and own pattern of a
/// page, with the names that they have in the file.
pub fn describe_content(page: &Document) -> serde_json::Value {
    let get = |key| page.get(key).map_or(serde_json::Value::Null, to_json);
    let mut content = json!({"i": get("i"), "b": get("b"), "q": get("q")});
    if page.get("mn").is_some() {
        content["mn"] = get("mn");
    }
    if page.get(PATTERN).is_some() {
        content[PATTERN] = get(PATTERN);
    }
    content
}

/// The images of a page, with its background image.
pub(crate) fn all_images_mut<'d, 'a>(
    page: &'d mut Document<'a>,
) -> impl Iterator<Item = &'d mut Document<'a>> {
    page.0
        .iter_mut()
        .flat_map(|(key, value)| match (key.as_ref(), value) {
            ("i", Value::Array(images)) => images.iter_mut().collect(),
            ("b", image) => vec![image],
            _ => Vec::new(),
        })
        .filter_map(|image| match image {
            Value::Document(image) => Some(image),
            _ => None,
        })
}

#[derive(Clone, Debug, PartialEq)]
pub struct Note<'a> {
    /// See [`Note::is_too_new`].
    pub version: i64,
    pub pages: Vec<Page<'a>>,
    /// The images that an old note had inside. They have to be saved in their
    /// own files, named by their index, before the note.
    pub inline_assets: Vec<Vec<u8>>,
    /// Everything else in the file.
    pub document: Document<'a>,
}

impl<'a> Note<'a> {
    /// Reads an `.sbn2` file.
    pub fn read(bytes: &'a [u8]) -> Result<Self, Error> {
        Self::from_document(Document::decode(bytes)?)
    }

    /// Reads an `.sbn` file, the format before `.sbn2`.
    pub fn read_json(text: &str) -> Result<Note<'static>, Error> {
        let json = serde_json::from_str(text).map_err(|error| Error::Json(error.to_string()))?;
        Note::from_document(match from_json(json) {
            Value::Document(document) => document,
            // The first versions were only a list of strokes
            strokes => Document(vec![("s".into(), strokes)]),
        })
    }

    fn from_document(mut document: Document<'a>) -> Result<Self, Error> {
        let version = match document.get("v") {
            None => 0,
            Some(value) => value.as_i64().ok_or(Error::BadField("v"))?,
        };
        move_into_pages(&mut document)?;
        let inline_assets = take_assets(&mut document)?;

        let mut pages = match document.take("z") {
            Some(Value::Array(pages)) => pages
                .into_iter()
                .map(|page| match page {
                    Value::Document(page) => Page::read(page),
                    _ => Err(Error::BadField("z")),
                })
                .collect::<Result<Vec<_>, _>>()?,
            _ => Vec::new(),
        };
        if version < FIRST_REDUCED_VERSION {
            for stroke in pages.iter_mut().flat_map(|page| &mut page.strokes) {
                if let Shape::Freehand(points) = &mut stroke.shape {
                    remove_redundant_points(points, stroke.options.size);
                }
            }
        }

        Ok(Self {
            version,
            pages,
            inline_assets,
            document,
        })
    }

    /// A new note with an empty page.
    pub fn new() -> Note<'static> {
        let entries = [
            ("v", Value::Int32(SBN_VERSION as i32)),
            ("ni", Value::Int32(0)),
            ("b", Value::Null),
            ("p", Value::String("".into())),
            ("l", Value::Int32(40)),
            ("lt", Value::Int32(3)),
            ("z", Value::Array(Vec::new())),
            ("c", Value::Null),
        ];
        Note {
            version: SBN_VERSION,
            pages: vec![Page::new(DEFAULT_PAGE_SIZE)],
            inline_assets: Vec::new(),
            document: Document(entries.map(|(key, value)| (key.into(), value)).into()),
        }
    }

    pub fn into_owned(self) -> Note<'static> {
        Note {
            version: self.version,
            pages: self.pages.into_iter().map(Page::into_owned).collect(),
            inline_assets: self.inline_assets,
            document: self.document.into_owned(),
        }
    }

    /// Whether a newer app saved the note, so that saving it here could lose data.
    pub fn is_too_new(&self) -> bool {
        match self.version {
            ..=SBN_VERSION => false,
            RECORDINGS_VERSION => !self.has_recordings(),
            _ => true,
        }
    }

    fn has_recordings(&self) -> bool {
        let recordings = self.document.get(RECORDINGS).and_then(Value::as_array);
        recordings.is_some_and(|recordings| !recordings.is_empty())
    }

    /// The contents for an `.sbn2` file. What this version doesn't know about
    /// is saved as it was read.
    pub fn write(&self) -> Result<Vec<u8>, Error> {
        if self.is_too_new() {
            return Err(Error::TooNew(self.version));
        }
        let mut document = self.document.clone();
        let version = if self.has_recordings() {
            RECORDINGS_VERSION
        } else {
            SBN_VERSION
        };
        document.set("v", Value::Int32(version as i32));
        let pages = self.pages.iter().cloned().enumerate();
        let pages = pages.map(|(index, page)| Value::Document(page.into_document(index)));
        document.set("z", Value::Array(pages.collect()));
        Ok(document.encode())
    }
}

impl Default for Note<'static> {
    fn default() -> Self {
        Note::new()
    }
}

/// Brings notes from before version 8 to the current structure, in which
/// strokes and images are inside their page.
fn move_into_pages(document: &mut Document) -> Result<(), Error> {
    let old_size = [document.remove("w"), document.remove("h")];
    let new_page = |[width, height]: [Option<Value<'_>>; 2]| {
        let mut page = Document::default();
        for (key, length) in [("w", width), ("h", height)] {
            if let Some(length) = length.and_then(|length| length.as_f64()) {
                page.set(key, Value::Double(length));
            }
        }
        page
    };

    let mut pages = match document.take("z") {
        None | Some(Value::Null) => Vec::new(),
        Some(Value::Array(pages)) => pages,
        Some(_) => return Err(Error::BadField("z")),
    };
    for page in &mut pages {
        // Pages used to be only [width, height]
        if let Value::Array(size) = page {
            let size = [size.first().cloned(), size.get(1).cloned()];
            *page = Value::Document(new_page(size));
        }
    }

    for key in ["s", "i"] {
        let items = match document.remove(key) {
            None | Some(Value::Null) => continue,
            Some(Value::Array(items)) => items,
            Some(_) => return Err(Error::BadField(key)),
        };
        for item in items {
            let index = match item.as_document().ok_or(Error::BadField(key))?.get("i") {
                None => 0,
                Some(index) => index
                    .as_i64()
                    .and_then(|index| usize::try_from(index).ok())
                    .filter(|index| *index < MAX_OLD_PAGES)
                    .ok_or(Error::BadField("i"))?,
            };
            while pages.len() <= index {
                pages.push(Value::Document(new_page(old_size.clone())));
            }
            let Value::Document(page) = &mut pages[index] else {
                return Err(Error::BadField("z"));
            };
            match page.0.iter_mut().find(|(name, _)| name == key) {
                Some((_, Value::Array(existing))) => existing.push(item),
                _ => page.set(key, Value::Array(vec![item])),
            }
        }
    }
    document.set("z", Value::Array(pages));
    Ok(())
}

/// Moves the images inside the note out of it, and leaves their index.
///
/// Since version 11 they were in one list; before, each was in its image.
fn take_assets(document: &mut Document) -> Result<Vec<Vec<u8>>, Error> {
    let mut assets = match document.remove("a") {
        None | Some(Value::Null) => Vec::new(),
        Some(Value::Array(assets)) => assets
            .into_iter()
            .map(|asset| match asset {
                Value::String(text) => BASE64_STANDARD
                    .decode(text.as_bytes())
                    .map_err(|_| Error::BadField("a")),
                asset => into_bytes(asset).ok_or(Error::BadField("a")),
            })
            .collect::<Result<_, _>>()?,
        Some(_) => return Err(Error::BadField("a")),
    };

    let Some((_, Value::Array(pages))) = document.0.iter_mut().find(|(key, _)| key == "z") else {
        return Ok(assets);
    };
    for page in pages {
        let Value::Document(page) = page else {
            continue;
        };
        for image in all_images_mut(page) {
            let contents = image
                .remove("b")
                .filter(|contents| *contents != Value::Null);
            if let Some(contents) = contents
                && image.get("a").is_none()
            {
                image.set("a", write_integer(assets.len() as i64));
                assets.push(into_bytes(contents).ok_or(Error::BadField("b"))?);
            }
        }
    }
    Ok(assets)
}

fn into_bytes(value: Value) -> Option<Vec<u8>> {
    match value {
        Value::Binary { bytes, .. } => Some(bytes.into_owned()),
        Value::String(text) => Some(text.into_owned().into_bytes()),
        Value::Array(bytes) => bytes
            .iter()
            .map(|byte| u8::try_from(byte.as_i64()?).ok())
            .collect(),
        _ => None,
    }
}

pub(crate) fn to_json(value: &Value) -> serde_json::Value {
    match value {
        Value::Double(number) => json!(number),
        Value::String(text) => json!(text),
        Value::Document(document) => document
            .0
            .iter()
            .map(|(key, value)| (key.to_string(), to_json(value)))
            .collect(),
        Value::Array(values) => values.iter().map(to_json).collect(),
        Value::Bool(value) => json!(value),
        Value::Int32(number) => json!(number),
        Value::Int64(number) => json!(number),
        Value::Null | Value::Binary { .. } => serde_json::Value::Null,
    }
}

pub(crate) fn from_json(json: serde_json::Value) -> Value<'static> {
    match json {
        serde_json::Value::Null => Value::Null,
        serde_json::Value::Bool(value) => Value::Bool(value),
        serde_json::Value::Number(number) => match number.as_i64() {
            Some(integer) => write_integer(integer),
            None => Value::Double(number.as_f64().unwrap_or(f64::NAN)),
        },
        serde_json::Value::String(text) => Value::String(text.into()),
        serde_json::Value::Array(values) => {
            Value::Array(values.into_iter().map(from_json).collect())
        }
        serde_json::Value::Object(entries) => Value::Document(Document(
            entries
                .into_iter()
                .map(|(key, value)| (key.into(), from_json(value)))
                .collect(),
        )),
    }
}

/// Uses the smallest type that fits, like the app.
pub(crate) fn write_integer(value: i64) -> Value<'static> {
    i32::try_from(value).map_or(Value::Int64(value), Value::Int32)
}

fn write_color(color: u32) -> Value<'static> {
    write_integer(color.into())
}

/// Leaves out what has its default value.
fn write_options(json: &mut Document, options: &StrokeOptions) {
    let default = StrokeOptions::default();
    let numbers = [
        ("s", options.size, default.size),
        ("t", options.thinning, default.thinning),
        ("sm", options.smoothing, default.smoothing),
        ("sl", options.streamline, default.streamline),
    ];
    for (key, value, default) in numbers {
        if value != default {
            json.set(key, Value::Double(value));
        }
    }
    for (key, end) in [("ts", options.start), ("te", options.end)] {
        match end.taper {
            Taper::None => {}
            Taper::Full => json.set(key, Value::Double(-1.0)),
            Taper::Length(length) => json.set(key, Value::Double(length)),
        }
    }
    let flags = [
        ("cs", options.start.cap, default.start.cap),
        ("ce", options.end.cap, default.end.cap),
        ("sp", options.simulate_pressure, default.simulate_pressure),
        ("f", options.is_complete, true),
    ];
    for (key, value, default) in flags {
        if value != default {
            json.set(key, Value::Bool(value));
        }
    }
}

fn write_points(points: &[InputPoint]) -> Value<'static> {
    let points = points.iter().filter(|point| point.position.is_finite());
    let points = points.map(|point| {
        let Vec2 { x, y } = point.position;
        let numbers = [Some(x), Some(y), point.pressure];
        let bytes = numbers.iter().flatten();
        let bytes: Vec<u8> = bytes.flat_map(|n| (*n as f32).to_le_bytes()).collect();
        Value::Binary {
            subtype: 0,
            bytes: Cow::Owned(bytes),
        }
    });
    Value::Array(points.collect())
}

fn read_options(json: &Document) -> Result<StrokeOptions, Error> {
    let default = StrokeOptions::default();
    let taper = |key| -> Result<Taper, Error> {
        Ok(match json.get(key) {
            None => Taper::None,
            Some(value) => match value.as_f64().ok_or(Error::BadField(key))? {
                0.0 => Taper::None,
                -1.0 => Taper::Full,
                length => Taper::Length(length),
            },
        })
    };
    Ok(StrokeOptions {
        size: number(json, "s", default.size)?,
        thinning: number(json, "t", default.thinning)?,
        smoothing: number(json, "sm", default.smoothing)?,
        streamline: number(json, "sl", default.streamline)?,
        simulate_pressure: boolean(json, "sp", default.simulate_pressure)?,
        start: End {
            cap: boolean(json, "cs", default.start.cap)?,
            taper: taper("ts")?,
        },
        end: End {
            cap: boolean(json, "ce", default.end.cap)?,
            taper: taper("te")?,
        },
        is_complete: boolean(json, "f", true)?,
    })
}

/// Points are two or three little-endian floats: x, y, and maybe pressure.
/// Before version 13 they were documents.
fn read_points(json: &Document) -> Result<Vec<InputPoint>, Error> {
    let bad = Error::BadField("p");
    let offset = Vec2::new(number(json, "ox", 0.0)?, number(json, "oy", 0.0)?);

    let points = json.get("p").and_then(Value::as_array).ok_or(bad.clone())?;
    points
        .iter()
        .map(|point| {
            let bytes = match point {
                Value::Binary { bytes, .. } => bytes,
                Value::Document(point) => {
                    let coordinate = |key| point.get(key).and_then(Value::as_f64);
                    let (Some(x), Some(y)) = (coordinate("x"), coordinate("y")) else {
                        return Err(bad.clone());
                    };
                    return Ok(InputPoint {
                        position: Vec2::new(x, y) + offset,
                        pressure: coordinate("p"),
                    });
                }
                _ => return Err(bad.clone()),
            };
            let (floats, _) = bytes.as_chunks::<4>();
            let mut floats = floats
                .iter()
                .map(|float| f64::from(f32::from_le_bytes(*float)));
            let (Some(x), Some(y)) = (floats.next(), floats.next()) else {
                return Err(bad.clone());
            };
            Ok(InputPoint {
                position: Vec2::new(x, y) + offset,
                pressure: floats.next(),
            })
        })
        .collect()
}

fn number(json: &Document, key: &'static str, default: f64) -> Result<f64, Error> {
    json.get(key).map_or(Ok(default), |value| {
        value.as_f64().ok_or(Error::BadField(key))
    })
}

fn boolean(json: &Document, key: &'static str, default: bool) -> Result<bool, Error> {
    json.get(key).map_or(Ok(default), |value| {
        value.as_bool().ok_or(Error::BadField(key))
    })
}

fn text<'d>(json: &'d Document, key: &'static str) -> Result<Option<&'d str>, Error> {
    json.get(key)
        .map(|value| value.as_str().ok_or(Error::BadField(key)))
        .transpose()
}

/// The documents in the array `key`, which may be missing.
fn documents<'d, 'a>(
    json: &'d Document<'a>,
    key: &'static str,
) -> Result<impl Iterator<Item = Result<&'d Document<'a>, Error>>, Error> {
    let values = match json.get(key) {
        None => &[],
        Some(value) => value.as_array().ok_or(Error::BadField(key))?,
    };
    Ok(values
        .iter()
        .map(move |value| value.as_document().ok_or(Error::BadField(key))))
}
