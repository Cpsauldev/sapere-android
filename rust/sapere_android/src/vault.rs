//! The functions of `NativeCore.kt` for protected files.

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass};
use jni::sys::jbyteArray;
use sapere_core::vault::{self, Envelope, Secret};
use zeroize::Zeroizing;

use crate::{Failure, throwing};

/// Passes arrays to `action`, and returns the one that it makes.
fn with_bytes<const N: usize>(
    env: &mut JNIEnv,
    arrays: [JByteArray; N],
    action: impl FnOnce([&[u8]; N]) -> Result<Option<Vec<u8>>, vault::Error>,
) -> jbyteArray {
    throwing(env, std::ptr::null_mut(), |env| {
        let mut contents = Vec::with_capacity(N);
        for array in &arrays {
            contents.push(Zeroizing::new(env.convert_byte_array(array)?));
        }
        let result = action(std::array::from_fn(|index| contents[index].as_slice()))?;
        let result = result.map(Zeroizing::new);
        let array = result.map(|bytes| env.byte_array_from_slice(&bytes));
        Ok::<_, Failure>(
            array
                .transpose()?
                .map_or(std::ptr::null_mut(), |array| array.into_raw()),
        )
    })
}

fn both(envelope: &Envelope, secret: &Secret) -> Vec<u8> {
    [envelope.bytes().as_slice(), secret.as_slice()].concat()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_createKey(
    mut env: JNIEnv,
    _: JClass,
    password: JByteArray,
) -> jbyteArray {
    with_bytes(&mut env, [password], |[password]| {
        let (envelope, secret) = Envelope::create(password)?;
        Ok(Some(both(&envelope, &secret)))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_changePassword(
    mut env: JNIEnv,
    _: JClass,
    envelope: JByteArray,
    key: JByteArray,
    password: JByteArray,
) -> jbyteArray {
    with_bytes(
        &mut env,
        [envelope, key, password],
        |[envelope, key, password]| {
            let key = vault::read_secret(key)?;
            let envelope = Envelope::read(envelope)?.with_password(&key, password)?;
            Ok(Some(envelope.bytes().to_vec()))
        },
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_unlock(
    mut env: JNIEnv,
    _: JClass,
    envelope: JByteArray,
    password: JByteArray,
) -> jbyteArray {
    with_bytes(&mut env, [envelope, password], |[envelope, password]| {
        let key = Envelope::read(envelope)?.unlock(password)?;
        Ok(key.map(|key| key.to_vec()))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_encrypt(
    mut env: JNIEnv,
    _: JClass,
    contents: JByteArray,
    envelope: JByteArray,
    key: JByteArray,
) -> jbyteArray {
    with_bytes(
        &mut env,
        [contents, envelope, key],
        |[contents, envelope, key]| {
            let key = vault::read_secret(key)?;
            vault::encrypt(contents, &Envelope::read(envelope)?, &key).map(Some)
        },
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_cpsauldev_sapere_core_NativeCore_decrypt(
    mut env: JNIEnv,
    _: JClass,
    file: JByteArray,
    key: JByteArray,
) -> jbyteArray {
    with_bytes(&mut env, [file, key], |[file, key]| {
        vault::decrypt(file, &vault::read_secret(key)?).map(Some)
    })
}
