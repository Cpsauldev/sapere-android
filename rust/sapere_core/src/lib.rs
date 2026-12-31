//! Sapere's core, independent of the UI.
//!
//! [`note`] reads and writes files, on top of [`bson`]. [`freehand`] turns pen
//! input into the outline that gets painted, and [`shapes`] into lines, circles,
//! and other shapes. [`editor`] holds an open note.
//!
//! [`dictionary`] finds words without a connection.
//!
//! [`speech`] reads books aloud.
//!
//! [`vault`] protects files with a password.
//!
//! The Flutter app is the reference for files and outlines. `tests/parity.rs` checks that
//! the results match it on the notes in the repository.

pub mod books;
pub mod bson;
pub mod dictionary;
pub mod editor;
pub mod freehand;
pub mod note;
pub mod shapes;
pub mod vault;

pub use sapere_speech as speech;
