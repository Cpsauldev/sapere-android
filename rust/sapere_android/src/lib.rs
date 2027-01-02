//! The functions of `NativeCore.kt`.
//!
//! A handle is a pointer to a `Mutex<Editor>`: Kotlin draws on the main thread
//! and saves on another one.

mod books;
mod dictionary;
mod speech;
mod theme;
mod vault;

use std::sync::{Mutex, MutexGuard, PoisonError};

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JFloatArray, JLongArray, JString};
use jni::sys::{
    jboolean, jbyteArray, jfloat, jfloatArray, jint, jintArray, jlong, jlongArray, jstring,
};
use sapere_core::bson::Value;
use sapere_core::editor::{Editor, Item, Paper, PdfPage, Selection};
use sapere_core::freehand::Vec2;
use sapere_core::note::{Note, Pen, Shape, Stroke};

type Failure = Box<dyn std::error::Error>;

/// Throws an `IOException` in Kotlin if `action` fails.
fn throwing<T>(
    env: &mut JNIEnv,
    fallback: T,
    action: impl FnOnce(&mut JNIEnv) -> Result<T, Failure>,
) -> T {
    action(env).unwrap_or_else(|error| {
        // A Java exception that is already pending stays as it is
        if !env.exception_check().unwrap_or(true) {
            let _ = env.throw_new("java/io/IOException", error.to_string());
        }
        fallback
    })
}

/// # Safety
///
/// `handle` must come from `open` or `create` and not have been closed.
unsafe fn editor<'a>(handle: jlong) -> MutexGuard<'a, Editor> {
    let editor = handle as *const Mutex<Editor>;
    // SAFETY: guaranteed by the caller
    unsafe { &*editor }
        .lock()
        .unwrap_or_else(PoisonError::into_inner)
}

fn into_handle(note: Note<'static>) -> jlong {
    Box::into_raw(Box::new(Mutex::new(Editor::new(note)))) as jlong
}

fn floats(env: &mut JNIEnv, numbers: &[f32]) -> Result<jfloatArray, Failure> {
    let array = env.new_float_array(i32::try_from(numbers.len())?)?;
    env.set_float_array_region(&array, 0, numbers)?;
    Ok(array.into_raw())
}

fn longs(env: &mut JNIEnv, numbers: &[i64]) -> Result<jlongArray, Failure> {
    let array = env.new_long_array(i32::try_from(numbers.len())?)?;
    env.set_long_array_region(&array, 0, numbers)?;
    Ok(array.into_raw())
}

fn read_longs(env: &mut JNIEnv, array: &JLongArray) -> Result<Vec<i64>, Failure> {
    let mut numbers = vec![0; env.get_array_length(array)? as usize];
    env.get_long_array_region(array, 0, &mut numbers)?;
    Ok(numbers)
}

/// The number of strokes, their ids, and the ids of the images.
fn write_selection(env: &mut JNIEnv, selection: &Selection) -> Result<jlongArray, Failure> {
    let mut ids = vec![selection.strokes.len() as i64];
    ids.extend(&selection.strokes);
    ids.extend(&selection.images);
    longs(env, &ids)
}

fn read_selection(env: &mut JNIEnv, array: &JLongArray) -> Result<Selection, Failure> {
    let ids = read_longs(env, array)?;
    let (count, ids) = ids.split_first().ok_or("empty selection")?;
    let count = usize::try_from(*count)?;
    let (strokes, images) = ids.split_at_checked(count).ok_or("damaged selection")?;
    Ok(Selection {
        strokes: strokes.to_vec(),
        images: images.to_vec(),
    })
}

fn read_points(env: &mut JNIEnv, array: &JFloatArray) -> Result<Vec<Vec2>, Failure> {
    let mut numbers = vec![0.0; env.get_array_length(array)? as usize];
    env.get_float_array_region(array, 0, &mut numbers)?;
    let points = numbers.as_chunks::<2>().0.iter();
    Ok(points
        .map(|[x, y]| Vec2::new((*x).into(), (*y).into()))
        .collect())
}

fn read_json(env: &mut JNIEnv, text: &JString) -> Result<serde_json::Value, Failure> {
    let text: String = env.get_string(text)?.into();
    Ok(serde_json::from_str(&text)?)
}

/// The order of the constants in `Pen.kt`.
const PENS: [Pen; 6] = [
    Pen::Fountain,
    Pen::Ballpoint,
    Pen::Pencil,
    Pen::Highlighter,
    Pen::Shape,
    Pen::Laser,
];

fn read_stroke(
    env: &mut JNIEnv,
    pen: jint,
    color: jint,
    size: jfloat,
    points: &JFloatArray,
) -> Result<Stroke, Failure> {
    let pen = usize::try_from(pen).ok().and_then(|pen| PENS.get(pen));
    let mut stroke = Stroke::new(*pen.ok_or("unknown pen")?, color as u32, size.into());
    let mut numbers = vec![0.0; env.get_array_length(points)? as usize];
    env.get_float_array_region(points, 0, &mut numbers)?;
    for &[x, y, pressure] in numbers.as_chunks::<3>().0 {
        let pressure = (!pressure.is_nan()).then_some(pressure.into());
        stroke.add_point(Vec2::new(x.into(), y.into()), pressure);
    }
    Ok(stroke)
}

fn flatten(outline: &[Vec2]) -> impl Iterator<Item = f32> {
    outline
        .iter()
        .flat_map(|point| [point.x as f32, point.y as f32])
}

/// Pen, shape, size, four numbers that depend on the shape, and the outline.
fn describe(stroke: &Stroke, outline: &[Vec2]) -> Vec<f32> {
    let pen = PENS.iter().position(|pen| *pen == stroke.pen);
    let (shape, numbers) = match stroke.shape {
        Shape::Freehand(_) => (0.0, [0.0; 4]),
        Shape::Circle { center, radius } => (1.0, [center.x, center.y, radius, 0.0]),
        Shape::Rectangle { top_left, size } => (2.0, [top_left.x, top_left.y, size.x, size.y]),
    };
    let mut description = vec![pen.unwrap_or(0) as f32, shape, stroke.options.size as f32];
    description.extend(numbers.map(|number| number as f32));
    description.extend(flatten(outline));
    description
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_create(
    _: JNIEnv,
    _: JClass,
) -> jlong {
    into_handle(Note::new())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_open(
    mut env: JNIEnv,
    _: JClass,
    contents: JByteArray,
    is_json: jboolean,
) -> jlong {
    throwing(&mut env, 0, |env| {
        let bytes = env.convert_byte_array(&contents)?;
        let note = if is_json != 0 {
            Note::read_json(std::str::from_utf8(&bytes)?)?
        } else {
            Note::read(&bytes)?.into_owned()
        };
        Ok(into_handle(note))
    })
}

/// # Safety
///
/// Like every function below, `handle` must be open. Closing it ends that.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_close(
    _: JNIEnv,
    _: JClass,
    handle: jlong,
) {
    // SAFETY: guaranteed by the caller
    drop(unsafe { Box::from_raw(handle as *mut Mutex<Editor>) });
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_write(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    current_page: jint,
) -> jbyteArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let bytes = unsafe { editor(handle) }.write(usize::try_from(current_page)?)?;
        Ok(env.byte_array_from_slice(&bytes)?.into_raw())
    })
}

/// Page count, page to open at, line height, line thickness, background
/// color, whether the background has a color, how many images were inside the
/// note, and whether the note is from a newer app and can't be saved.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_info(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let note = editor.note();
        let paper = editor.paper();
        let info = [
            editor.page_count() as i64,
            note.document.get("c").and_then(Value::as_i64).unwrap_or(0),
            paper.line_height,
            paper.line_thickness,
            paper.color.unwrap_or(0).into(),
            paper.color.is_some().into(),
            note.inline_assets.len() as i64,
            note.is_too_new().into(),
        ];
        longs(env, &info)
    })
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_pattern(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
) -> jstring {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        Ok(env.new_string(&editor.paper().pattern)?.into_raw())
    })
}

/// The images and typed text of a page, as JSON.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_content(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
) -> jstring {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let content = unsafe { editor(handle) }.content(usize::try_from(page)?);
        Ok(env.new_string(content.to_string())?.into_raw())
    })
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_inlineAsset(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    index: jint,
) -> jbyteArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let assets = &editor.note().inline_assets;
        let asset = assets.get(usize::try_from(index)?).ok_or("no such image")?;
        Ok(env.byte_array_from_slice(asset)?.into_raw())
    })
}

/// Width and height.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_pageSize(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
) -> jfloatArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let size = unsafe { editor(handle) }.page_size(usize::try_from(page)?);
        let size = size.ok_or("no such page")?;
        floats(env, &[size.x as f32, size.y as f32])
    })
}

/// The ids of the strokes on a page, in drawing order.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_strokeIds(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let items = editor.items(usize::try_from(page)?);
        let ids: Vec<_> = items.iter().map(|item| item.id).collect();
        longs(env, &ids)
    })
}

/// See [`describe`].
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_stroke(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    index: jint,
) -> jfloatArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let item = editor
            .items(usize::try_from(page)?)
            .get(usize::try_from(index)?);
        let Item {
            stroke, outline, ..
        } = &**item.ok_or("no such stroke")?;
        floats(env, &describe(stroke, outline))
    })
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_strokeColor(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    index: jint,
) -> jint {
    throwing(&mut env, 0, |_| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let item = editor
            .items(usize::try_from(page)?)
            .get(usize::try_from(index)?);
        Ok(item.ok_or("no such stroke")?.stroke.color as jint)
    })
}

/// The outline of a stroke that is still being drawn. `points` holds x, y,
/// pressure for each point, with NaN for unknown pressure.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_outline(
    mut env: JNIEnv,
    _: JClass,
    pen: jint,
    size: jfloat,
    points: JFloatArray,
) -> jfloatArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let mut stroke = read_stroke(env, pen, 0, size, &points)?;
        let outline: Vec<_> = flatten(&stroke.outline()).collect();
        floats(env, &outline)
    })
}

/// The shape that a stroke looks like so far. See [`describe`].
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_shape(
    mut env: JNIEnv,
    _: JClass,
    size: jfloat,
    points: JFloatArray,
) -> jfloatArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let mut stroke = read_stroke(env, 4, 0, size, &points)?;
        stroke.become_shape();
        let outline = stroke.outline();
        floats(env, &describe(&stroke, &outline))
    })
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_addStroke(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    pen: jint,
    color: jint,
    size: jfloat,
    points: JFloatArray,
    straighten: jboolean,
) {
    throwing(&mut env, (), |env| {
        let mut stroke = read_stroke(env, pen, color, size, &points)?;
        if stroke.pen == Pen::Shape {
            stroke.become_shape();
        } else if straighten != 0 {
            stroke.straighten();
        }
        // SAFETY: guaranteed by the caller
        unsafe { editor(handle) }.add(usize::try_from(page)?, stroke);
        Ok(())
    });
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_erase(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    x: jfloat,
    y: jfloat,
    reach: jfloat,
) -> jboolean {
    throwing(&mut env, 0, |_| {
        let position = Vec2::new(x.into(), y.into());
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        Ok(editor
            .erase(usize::try_from(page)?, position, reach.into())
            .into())
    })
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_finishErasing(
    _: JNIEnv,
    _: JClass,
    handle: jlong,
) {
    // SAFETY: guaranteed by the caller
    unsafe { editor(handle) }.finish_erasing();
}

/// Bit 0: something can be undone. Bit 1: something can be redone.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_history(
    _: JNIEnv,
    _: JClass,
    handle: jlong,
) -> jint {
    // SAFETY: guaranteed by the caller
    let editor = unsafe { editor(handle) };
    jint::from(editor.can_undo()) | jint::from(editor.can_redo()) << 1
}

/// Returns the page that changed, or -1.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_undo(
    _: JNIEnv,
    _: JClass,
    handle: jlong,
    current_page: jint,
) -> jint {
    // SAFETY: guaranteed by the caller
    let page = unsafe { editor(handle) }.undo(current_page.max(0) as usize);
    page.map_or(-1, |page| page as jint)
}

/// Returns the page that changed, or -1.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_redo(
    _: JNIEnv,
    _: JClass,
    handle: jlong,
    current_page: jint,
) -> jint {
    // SAFETY: guaranteed by the caller
    let page = unsafe { editor(handle) }.redo(current_page.max(0) as usize);
    page.map_or(-1, |page| page as jint)
}

/// Goes up with each change to what is on a page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_revision(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
) -> jlong {
    throwing(&mut env, 0, |_| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        Ok(editor.revision(usize::try_from(page)?))
    })
}

/// What is inside a line, which is x and y of each point.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_select(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    lasso: JFloatArray,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let lasso = read_points(env, &lasso)?;
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let selection = editor.select(usize::try_from(page)?, &lasso);
        write_selection(env, &selection)
    })
}

/// The topmost stroke or image at a position.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_selectAt(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    x: jfloat,
    y: jfloat,
    reach: jfloat,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let position = Vec2::new(x.into(), y.into());
        let selection = editor.select_at(usize::try_from(page)?, position, reach.into());
        write_selection(env, &selection)
    })
}

/// Left, top, right, and bottom, or nothing if the selection is empty.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_selectionBounds(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    selection: JLongArray,
) -> jfloatArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let selection = read_selection(env, &selection)?;
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let bounds = editor.selection_bounds(usize::try_from(page)?, &selection);
        let corners = bounds.map(|(from, to)| [from, to]);
        let numbers: Vec<_> = corners
            .iter()
            .flat_map(|corners| flatten(corners))
            .collect();
        floats(env, &numbers)
    })
}

/// Returns the selection where it is now.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_transform(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    selection: JLongArray,
    to_page: jint,
    scale: jfloat,
    x: jfloat,
    y: jfloat,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let selection = read_selection(env, &selection)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        let moved = editor.transform(
            usize::try_from(page)?,
            &selection,
            usize::try_from(to_page)?,
            scale.into(),
            Vec2::new(x.into(), y.into()),
        );
        write_selection(env, &moved)
    })
}

/// Deletes the selected strokes and images.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_deleteSelection(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    selection: JLongArray,
) {
    throwing(&mut env, (), |env| {
        let selection = read_selection(env, &selection)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.delete(usize::try_from(page)?, &selection);
        Ok(())
    });
}

/// Returns the selection with its new color.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_recolor(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    selection: JLongArray,
    color: jint,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let selection = read_selection(env, &selection)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        let recolored = editor.recolor(usize::try_from(page)?, &selection, color as u32);
        write_selection(env, &recolored)
    })
}

/// The selection in the format that `paste` reads.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_copy(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    selection: JLongArray,
) -> jbyteArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let selection = read_selection(env, &selection)?;
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        let copy = editor.copy(usize::try_from(page)?, &selection);
        Ok(env.byte_array_from_slice(&copy)?.into_raw())
    })
}

/// `assets` has pairs of the number that an image file had where it was
/// copied and the one that it has here.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_paste(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    copy: JByteArray,
    x: jfloat,
    y: jfloat,
    assets: JLongArray,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let copy = env.convert_byte_array(&copy)?;
        let assets = read_longs(env, &assets)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        let new_asset = |asset| {
            let pairs = assets.as_chunks::<2>().0.iter();
            let mut pairs = pairs.filter(|[old, _]| *old == asset);
            pairs.next().map_or(asset, |[_, new]| *new)
        };
        let offset = Vec2::new(x.into(), y.into());
        let pasted = editor.paste(usize::try_from(page)?, &copy, offset, new_asset)?;
        write_selection(env, &pasted)
    })
}

/// Adds an image, described like in the file. Returns it as a selection.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_addImage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    image: JString,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let image = read_json(env, &image)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        let added = editor.add_image(usize::try_from(page)?, image)?;
        write_selection(env, &added)
    })
}

/// Sets whether the dark theme inverts an image.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setInvertible(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    id: jlong,
    is_invertible: jboolean,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.set_invertible(usize::try_from(page)?, id, is_invertible != 0);
        Ok(())
    });
}

/// Without an image, which is -1, the background becomes an image again.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setBackgroundImage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    id: jlong,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.set_background_image(usize::try_from(page)?, (id >= 0).then_some(id));
        Ok(())
    });
}

/// Replaces the typed text of a page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setText(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    text: JString,
    is_same_edit: jboolean,
) {
    throwing(&mut env, (), |env| {
        let text = read_json(env, &text)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.set_text(usize::try_from(page)?, text, is_same_edit != 0);
        Ok(())
    });
}

/// Replaces the notes in the margin of a page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setMarginNotes(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    notes: JString,
) {
    throwing(&mut env, (), |env| {
        let notes = read_json(env, &notes)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.set_margin_notes(usize::try_from(page)?, notes);
        Ok(())
    });
}

/// The titles of the pages, as a JSON array.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_headings(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
) -> jstring {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let headings = unsafe { editor(handle) }.headings();
        Ok(env.new_string(headings.to_string())?.into_raw())
    })
}

/// Without a title, the page isn't in the contents.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setHeading(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    heading: JString,
) {
    throwing(&mut env, (), |env| {
        let heading = if heading.is_null() {
            None
        } else {
            Some(read_json(env, &heading)?)
        };
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.set_heading(usize::try_from(page)?, heading);
        Ok(())
    });
}

/// Without a pattern, the page is like the rest of the note.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setPagePattern(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    pattern: JString,
) {
    throwing(&mut env, (), |env| {
        let pattern = if pattern.is_null() {
            None
        } else {
            Some(env.get_string(&pattern)?.into())
        };
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.set_page_pattern(usize::try_from(page)?, pattern);
        Ok(())
    });
}

/// Adds an empty page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_insertPage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    is_same_edit: jboolean,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.insert_page(usize::try_from(page)?, is_same_edit != 0);
        Ok(())
    });
}

/// Makes the paper at least `ratio` times as tall as it's wide.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_fillHeight(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    ratio: jfloat,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.fill_height(ratio.into());
        Ok(())
    });
}

/// Gives the paper the shape of the screen, with space for what is on it.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_fitScreen(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    ratio: jfloat,
    text_height: jfloat,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.fit_screen(ratio.into(), text_height.into());
        Ok(())
    });
}

/// Adds a copy after the page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_duplicatePage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.duplicate_page(usize::try_from(page)?);
        Ok(())
    });
}

/// Deletes a page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_deletePage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.delete_page(usize::try_from(page)?);
        Ok(())
    });
}

/// Removes everything from a page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_clearPage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.clear_page(usize::try_from(page)?);
        Ok(())
    });
}

/// Moves a page to another position.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_movePage(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    page: jint,
    to: jint,
) {
    throwing(&mut env, (), |_| {
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.move_page(usize::try_from(page)?, usize::try_from(to)?);
        Ok(())
    });
}

/// Adds the pages of a PDF, with the width and height of each one. Returns
/// the position of the first.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_insertPdf(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    asset: jlong,
    sizes: JFloatArray,
) -> jint {
    throwing(&mut env, 0, |env| {
        let sizes = read_points(env, &sizes)?;
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        let pages = sizes.into_iter().enumerate();
        let pages: Vec<_> = pages.map(|(index, size)| PdfPage { index, size }).collect();
        Ok(jint::try_from(editor.insert_pdf(asset, &pages))?)
    })
}

/// Changes the background of every page.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setPaper(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    pattern: JString,
    color: jint,
    has_color: jboolean,
    line_height: jint,
    line_thickness: jint,
) {
    throwing(&mut env, (), |env| {
        let pattern = env.get_string(&pattern)?.into();
        // SAFETY: guaranteed by the caller
        let mut editor = unsafe { editor(handle) };
        editor.set_paper(Paper {
            pattern,
            color: (has_color != 0).then_some(color as u32),
            line_height: line_height.into(),
            line_thickness: line_thickness.into(),
        });
        Ok(())
    });
}

/// The numbers of the image files that are on the pages.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_usedAssets(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
) -> jlongArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        longs(env, &editor.used_assets())
    })
}

/// The cover as JSON, or nothing.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_cover(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
) -> jstring {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let editor = unsafe { editor(handle) };
        match editor.cover() {
            Some(cover) => Ok(env.new_string(cover)?.into_raw()),
            None => Ok(std::ptr::null_mut()),
        }
    })
}

/// Without a cover, the first page is shown.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setCover(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    cover: JString,
) {
    throwing(&mut env, (), |env| {
        let cover = if cover.is_null() {
            None
        } else {
            Some(env.get_string(&cover)?.into())
        };
        // SAFETY: guaranteed by the caller
        unsafe { editor(handle) }.set_cover(cover);
        Ok(())
    });
}

/// The recordings of the note, as a JSON array.
///
/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_recordings(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
) -> jstring {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        // SAFETY: guaranteed by the caller
        let recordings = unsafe { editor(handle) }.recordings();
        Ok(env.new_string(recordings.to_string())?.into_raw())
    })
}

/// # Safety
///
/// `handle` must be open.
#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_setRecordings(
    mut env: JNIEnv,
    _: JClass,
    handle: jlong,
    recordings: JString,
) {
    throwing(&mut env, (), |env| {
        let recordings = read_json(env, &recordings)?;
        // SAFETY: guaranteed by the caller
        unsafe { editor(handle) }.set_recordings(recordings);
        Ok(())
    });
}

/// The colors of the app for the one that the person chose.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_themeColors(
    mut env: JNIEnv,
    _: JClass,
    seed: jint,
    is_dark: jboolean,
) -> jintArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let colors: Vec<_> = theme::colors(seed as u32, is_dark != 0)
            .into_iter()
            .map(|color| color as jint)
            .collect();
        let array = env.new_int_array(i32::try_from(colors.len())?)?;
        env.set_int_array_region(&array, 0, &colors)?;
        Ok(array.into_raw())
    })
}
