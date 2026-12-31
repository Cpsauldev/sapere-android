//! The function of `NativeBooks.kt`.

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::jint;
use sapere_core::books::{Failure as BookFailure, convert};

use crate::throwing;

const CONVERTED: jint = 0;
const ALREADY_EPUB: jint = 1;
const PROTECTED: jint = 2;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_books_NativeBooks_convert(
    mut env: JNIEnv,
    _: JClass,
    input: JString,
    name: JString,
    output: JString,
) -> jint {
    throwing(&mut env, 0, |env| {
        let input: String = env.get_string(&input)?.into();
        let name: String = env.get_string(&name)?.into();
        let output: String = env.get_string(&output)?.into();
        match convert(input.as_ref(), &name, output.as_ref()) {
            Ok(true) => Ok(CONVERTED),
            Ok(false) => Ok(ALREADY_EPUB),
            Err(BookFailure::Protected) => Ok(PROTECTED),
            Err(error) => Err(error.into()),
        }
    })
}
