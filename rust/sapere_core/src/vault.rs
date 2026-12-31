//! Files protected with a password.
//!
//! A protected note keeps its file names, but the contents of each file are
//! replaced with:
//!
//! | Bytes   | Contents                                              |
//! |---------|-------------------------------------------------------|
//! | 0-8     | ASCII `SAPERENC`                                      |
//! | 8       | Format version: 1                                     |
//! | 9       | Key derivation: 1 (Argon2id v1.3)                     |
//! | 10      | Cipher: 1 (XChaCha20-Poly1305)                        |
//! | 11      | Reserved: 0                                           |
//! | 12-16   | Argon2 memory in KiB (all integers are little-endian) |
//! | 16-20   | Argon2 iterations                                     |
//! | 20-24   | Argon2 parallelism                                    |
//! | 24-40   | Argon2 salt                                           |
//! | 40-56   | Key id                                                |
//! | 56-80   | Nonce of the wrapped key                              |
//! | 80-128  | Wrapped key: 32 encrypted bytes and a 16 byte tag     |
//! | 128-152 | Nonce of the contents                                 |
//! | 152-    | Encrypted contents and a 16 byte tag                  |
//!
//! The first 128 bytes are the [`Envelope`]. It holds the random key that
//! encrypts the contents, itself encrypted with a key that comes from the
//! password. So changing the password doesn't encrypt the contents again.
//!
//! The associated data is bytes 0-56 for the wrapped key, and bytes 0-9, 10,
//! and 40-56 for the contents.

use std::fmt;

use argon2::{Algorithm, Argon2, Params, Version};
use chacha20poly1305::aead::{Aead, Payload};
use chacha20poly1305::{KeyInit, XChaCha20Poly1305, XNonce};
use zeroize::Zeroizing;

const MAGIC: &[u8; 8] = b"SAPERENC";
pub const ENVELOPE_LENGTH: usize = 128;
pub const SECRET_LENGTH: usize = 32;
const NONCE_LENGTH: usize = 24;
const TAG_LENGTH: usize = 16;
const CONTENTS_START: usize = ENVELOPE_LENGTH + NONCE_LENGTH;

/// In KiB.
const MEMORY: u32 = 64 * 1024;
const ITERATIONS: u32 = 3;

/// The file can come from anywhere, so it can't ask for more than this.
const MAX_MEMORY: u32 = 256 * 1024;
const MAX_ITERATIONS: u32 = 16;
const MAX_PARALLELISM: u32 = 16;

#[derive(Debug, PartialEq, Eq)]
pub enum Error {
    NotProtected,
    /// A newer app protected the file.
    TooNew,
    BadParameters,
    /// The key is for another file, or the file was changed.
    Damaged,
    NoRandomness,
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Error::NotProtected => "the file isn't protected",
            Error::TooNew => "a newer app protected the file",
            Error::BadParameters => "the file asks for too much work to open it",
            Error::Damaged => "the protected file is damaged",
            Error::NoRandomness => "the system has no random numbers",
        })
    }
}

impl std::error::Error for Error {}

/// The key that encrypts the contents. It's erased from memory when dropped.
pub type Secret = Zeroizing<[u8; SECRET_LENGTH]>;

/// Whether these are the first bytes of a protected file.
pub fn is_protected(start: &[u8]) -> bool {
    start.starts_with(MAGIC)
}

/// The first bytes of a protected file, which have its key.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Envelope([u8; ENVELOPE_LENGTH]);

impl Envelope {
    /// Reads the envelope at the start of a file.
    pub fn read(file: &[u8]) -> Result<Self, Error> {
        if !is_protected(file) {
            return Err(Error::NotProtected);
        }
        let bytes = file.first_chunk().ok_or(Error::Damaged)?;
        if bytes[8..11] != [1, 1, 1] {
            return Err(Error::TooNew);
        }
        let envelope = Self(*bytes);
        let is_reasonable = envelope.memory() <= MAX_MEMORY
            && (1..=MAX_ITERATIONS).contains(&envelope.iterations())
            && (1..=MAX_PARALLELISM).contains(&envelope.parallelism());
        is_reasonable
            .then_some(envelope)
            .ok_or(Error::BadParameters)
    }

    /// Makes a new key, protected with a password.
    pub fn create(password: &[u8]) -> Result<(Self, Secret), Error> {
        let mut secret = Secret::default();
        fill(&mut *secret)?;
        let mut id = [0; 16];
        fill(&mut id)?;
        Ok((Self::wrap(&id, &secret, password)?, secret))
    }

    /// Protects the same key with another password.
    pub fn with_password(&self, secret: &Secret, password: &[u8]) -> Result<Self, Error> {
        Self::wrap(&self.0[40..56], secret, password)
    }

    fn wrap(id: &[u8], secret: &Secret, password: &[u8]) -> Result<Self, Error> {
        let mut bytes = [0; ENVELOPE_LENGTH];
        bytes[..8].copy_from_slice(MAGIC);
        bytes[8..11].copy_from_slice(&[1, 1, 1]);
        bytes[12..16].copy_from_slice(&MEMORY.to_le_bytes());
        bytes[16..20].copy_from_slice(&ITERATIONS.to_le_bytes());
        bytes[20..24].copy_from_slice(&1_u32.to_le_bytes());
        fill(&mut bytes[24..40])?;
        bytes[40..56].copy_from_slice(id);
        fill(&mut bytes[56..80])?;
        let mut envelope = Self(bytes);
        let wrapped = envelope
            .password_cipher(password)?
            .encrypt(&nonce(&bytes[56..80])?, payload(&**secret, &bytes[..56]))
            .map_err(|_| Error::Damaged)?;
        envelope.0[80..].copy_from_slice(&wrapped);
        Ok(envelope)
    }

    /// Returns `None` if the password is wrong. It's slow on purpose.
    pub fn unlock(&self, password: &[u8]) -> Result<Option<Secret>, Error> {
        let cipher = self.password_cipher(password)?;
        let wrapped = payload(&self.0[80..], &self.0[..56]);
        let Ok(secret) = cipher.decrypt(&nonce(&self.0[56..80])?, wrapped) else {
            return Ok(None);
        };
        read_secret(&Zeroizing::new(secret)).map(Some)
    }

    pub fn bytes(&self) -> &[u8; ENVELOPE_LENGTH] {
        &self.0
    }

    fn number(&self, start: usize) -> u32 {
        u32::from_le_bytes(std::array::from_fn(|index| self.0[start + index]))
    }

    fn memory(&self) -> u32 {
        self.number(12)
    }

    fn iterations(&self) -> u32 {
        self.number(16)
    }

    fn parallelism(&self) -> u32 {
        self.number(20)
    }

    fn password_cipher(&self, password: &[u8]) -> Result<XChaCha20Poly1305, Error> {
        let params = Params::new(
            self.memory(),
            self.iterations(),
            self.parallelism(),
            Some(SECRET_LENGTH),
        );
        let params = params.map_err(|_| Error::BadParameters)?;
        let mut key = Secret::default();
        Argon2::new(Algorithm::Argon2id, Version::V0x13, params)
            .hash_password_into(password, &self.0[24..40], &mut *key)
            .map_err(|_| Error::BadParameters)?;
        cipher(&key)
    }

    fn contents_data(&self) -> Vec<u8> {
        [&self.0[..9], &self.0[10..11], &self.0[40..56]].concat()
    }
}

/// Encrypts the contents of a file.
pub fn encrypt(contents: &[u8], envelope: &Envelope, secret: &Secret) -> Result<Vec<u8>, Error> {
    let mut file = Vec::with_capacity(CONTENTS_START + contents.len() + TAG_LENGTH);
    file.extend(envelope.bytes());
    file.resize(CONTENTS_START, 0);
    fill(&mut file[ENVELOPE_LENGTH..])?;
    let nonce = nonce(&file[ENVELOPE_LENGTH..])?;
    let encrypted = cipher(secret)?
        .encrypt(&nonce, payload(contents, &envelope.contents_data()))
        .map_err(|_| Error::Damaged)?;
    file.extend(encrypted);
    Ok(file)
}

/// Returns the contents of a file that was encrypted.
pub fn decrypt(file: &[u8], secret: &Secret) -> Result<Vec<u8>, Error> {
    let envelope = Envelope::read(file)?;
    let (start, encrypted) = file
        .split_at_checked(CONTENTS_START)
        .ok_or(Error::Damaged)?;
    cipher(secret)?
        .decrypt(
            &nonce(&start[ENVELOPE_LENGTH..])?,
            payload(encrypted, &envelope.contents_data()),
        )
        .map_err(|_| Error::Damaged)
}

pub fn read_secret(bytes: &[u8]) -> Result<Secret, Error> {
    let bytes = bytes.try_into().map_err(|_| Error::Damaged)?;
    Ok(Zeroizing::new(bytes))
}

fn cipher(key: &Secret) -> Result<XChaCha20Poly1305, Error> {
    XChaCha20Poly1305::new_from_slice(&**key).map_err(|_| Error::Damaged)
}

fn nonce(bytes: &[u8]) -> Result<XNonce, Error> {
    XNonce::try_from(bytes).map_err(|_| Error::Damaged)
}

fn payload<'a>(msg: &'a [u8], aad: &'a [u8]) -> Payload<'a, 'a> {
    Payload { msg, aad }
}

fn fill(bytes: &mut [u8]) -> Result<(), Error> {
    getrandom::fill(bytes).map_err(|_| Error::NoRandomness)
}

#[cfg(test)]
mod tests {
    use super::*;

    // Made with libsodium, for the tests of the Flutter app
    const NOTE: &[u8] = include_bytes!("../../../test/protected_examples/separate_assets.sbn2");
    const IMAGE: &[u8] = include_bytes!("../../../test/protected_examples/separate_assets.sbn2.0");
    const PLAIN_NOTE: &[u8] = include_bytes!("../../../test/sbn_examples/v19_separate_assets.sbn2");
    const PLAIN_IMAGE: &[u8] =
        include_bytes!("../../../test/sbn_examples/v19_separate_assets.sbn2.0");

    #[test]
    fn opens_files_from_another_library() {
        let envelope = Envelope::read(NOTE).unwrap();
        let secret = envelope.unlock("contraseña de prueba".as_bytes());
        let secret = secret.unwrap().unwrap();
        assert!(decrypt(NOTE, &secret).unwrap() == PLAIN_NOTE);
        assert!(decrypt(IMAGE, &secret).unwrap() == PLAIN_IMAGE);
        assert!(envelope.unlock(b"another").unwrap().is_none());
    }

    #[test]
    fn changes_the_password() {
        let (old, secret) = Envelope::create(b"old").unwrap();
        let mut file = encrypt(b"contents", &old, &secret).unwrap();
        let new = old.with_password(&secret, b"new").unwrap();
        file[..ENVELOPE_LENGTH].copy_from_slice(new.bytes());

        let envelope = Envelope::read(&file).unwrap();
        assert!(envelope.unlock(b"old").unwrap().is_none());
        let secret = envelope.unlock(b"new").unwrap().unwrap();
        assert_eq!(decrypt(&file, &secret).unwrap(), b"contents");
    }

    #[test]
    fn notices_every_change() {
        let (envelope, secret) = Envelope::create(b"password").unwrap();
        let file = encrypt(b"contents", &envelope, &secret).unwrap();
        for index in ENVELOPE_LENGTH..file.len() {
            let mut damaged = file.clone();
            damaged[index] ^= 1;
            assert_eq!(decrypt(&damaged, &secret), Err(Error::Damaged));
        }
        for length in ENVELOPE_LENGTH..file.len() {
            assert_eq!(decrypt(&file[..length], &secret), Err(Error::Damaged));
        }
        // Each file has its own nonce
        assert_ne!(encrypt(b"contents", &envelope, &secret).unwrap(), file);
    }

    #[test]
    fn rejects_files_that_it_cannot_open() {
        assert_eq!(Envelope::read(PLAIN_NOTE), Err(Error::NotProtected));
        assert_eq!(Envelope::read(&NOTE[..100]), Err(Error::Damaged));
        let changed = |index, value| {
            let mut file = NOTE.to_vec();
            file[index] = value;
            Envelope::read(&file).unwrap_err()
        };
        assert_eq!(changed(8, 2), Error::TooNew);
        assert_eq!(changed(15, 1), Error::BadParameters);
        assert_eq!(changed(16, 0), Error::BadParameters);
        assert_eq!(changed(20, 17), Error::BadParameters);
    }
}
