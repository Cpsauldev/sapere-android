//! The functions of `NativeDictionary.kt`.

use std::path::{Path, PathBuf};

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jint, jobjectArray};
use sapere_core::dictionary::{Dictionary, Kind, convert_list, convert_stardict};

use crate::{Failure, throwing};

fn path(env: &mut JNIEnv, text: &JString) -> Result<PathBuf, Failure> {
    Ok(String::from(env.get_string(text)?).into())
}

/// Returns how many words it has. `synonyms` can be null.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_books_NativeDictionary_convertStarDict(
    mut env: JNIEnv,
    _: JClass,
    info: JString,
    index: JString,
    synonyms: JString,
    definitions: JString,
    output: JString,
) -> jint {
    throwing(&mut env, 0, |env| {
        let info: String = env.get_string(&info)?.into();
        let synonyms = if synonyms.is_null() {
            None
        } else {
            Some(path(env, &synonyms)?)
        };
        let count = convert_stardict(
            &info,
            &path(env, &index)?,
            synonyms.as_deref(),
            &path(env, &definitions)?,
            &path(env, &output)?,
        )?;
        Ok(jint::try_from(count)?)
    })
}

/// Returns how many words it has.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_books_NativeDictionary_convertList(
    mut env: JNIEnv,
    _: JClass,
    input: JString,
    output: JString,
) -> jint {
    throwing(&mut env, 0, |env| {
        Ok(jint::try_from(convert_list(
            &path(env, &input)?,
            &path(env, &output)?,
        )?)?)
    })
}

/// The word, the kind of text, and the text of each meaning, one after the other.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_books_NativeDictionary_lookUp(
    mut env: JNIEnv,
    _: JClass,
    file: JString,
    word: JString,
) -> jobjectArray {
    throwing(&mut env, std::ptr::null_mut(), |env| {
        let file = path(env, &file)?;
        let word: String = env.get_string(&word)?.into();
        let entries = Dictionary::open(Path::new(&file))?.look_up(&word)?;
        let texts: Vec<_> = entries
            .into_iter()
            .flat_map(|entry| {
                let kind = match entry.kind {
                    Kind::Plain => "plain",
                    Kind::Html => "html",
                    Kind::Form => "form",
                };
                [entry.word, kind.to_owned(), entry.text]
            })
            .collect();
        let array = env.new_object_array(
            i32::try_from(texts.len())?,
            "java/lang/String",
            JString::default(),
        )?;
        for (position, text) in texts.iter().enumerate() {
            let text = env.new_string(text)?;
            env.set_object_array_element(&array, i32::try_from(position)?, &text)?;
            env.delete_local_ref(text)?;
        }
        Ok(array.into_raw())
    })
}
