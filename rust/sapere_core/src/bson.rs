//! The subset of BSON used by `.sbn2` files.
//!
//! Decoding borrows strings and binary data from the input instead of copying
//! them. Encoding a decoded document gives back the same bytes, so fields that
//! this version doesn't know about survive a load and save.

use std::borrow::Cow;
use std::fmt;

/// Notes come from disk or from a sync server, so nesting has to be bounded
/// for a malformed file not to overflow the stack.
const MAX_DEPTH: usize = 100;

#[derive(Clone, Debug, PartialEq)]
pub enum Value<'a> {
    Double(f64),
    String(Cow<'a, str>),
    Document(Document<'a>),
    Array(Vec<Value<'a>>),
    Binary { subtype: u8, bytes: Cow<'a, [u8]> },
    Bool(bool),
    Null,
    Int32(i32),
    Int64(i64),
}

impl<'a> Value<'a> {
    pub fn into_owned(self) -> Value<'static> {
        match self {
            Value::Double(value) => Value::Double(value),
            Value::String(text) => Value::String(text.into_owned().into()),
            Value::Document(document) => Value::Document(document.into_owned()),
            Value::Array(values) => {
                Value::Array(values.into_iter().map(Value::into_owned).collect())
            }
            Value::Binary { subtype, bytes } => Value::Binary {
                subtype,
                bytes: bytes.into_owned().into(),
            },
            Value::Bool(value) => Value::Bool(value),
            Value::Null => Value::Null,
            Value::Int32(value) => Value::Int32(value),
            Value::Int64(value) => Value::Int64(value),
        }
    }

    pub fn as_f64(&self) -> Option<f64> {
        match *self {
            Value::Double(value) => Some(value),
            Value::Int32(value) => Some(value.into()),
            Value::Int64(value) => Some(value as f64),
            _ => None,
        }
    }

    pub fn as_i64(&self) -> Option<i64> {
        match *self {
            Value::Int32(value) => Some(value.into()),
            Value::Int64(value) => Some(value),
            _ => None,
        }
    }

    pub fn as_bool(&self) -> Option<bool> {
        match *self {
            Value::Bool(value) => Some(value),
            _ => None,
        }
    }

    pub fn as_str(&self) -> Option<&str> {
        match self {
            Value::String(value) => Some(value),
            _ => None,
        }
    }

    pub fn as_array(&self) -> Option<&[Value<'a>]> {
        match self {
            Value::Array(values) => Some(values),
            _ => None,
        }
    }

    pub fn as_document(&self) -> Option<&Document<'a>> {
        match self {
            Value::Document(document) => Some(document),
            _ => None,
        }
    }
}

/// Key-value pairs in file order.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Document<'a>(pub Vec<(Cow<'a, str>, Value<'a>)>);

impl<'a> Document<'a> {
    pub fn into_owned(self) -> Document<'static> {
        let entries = self.0.into_iter();
        Document(
            entries
                .map(|(key, value)| (key.into_owned().into(), value.into_owned()))
                .collect(),
        )
    }

    /// The value for `key`, or `None` if it is missing or null.
    ///
    /// The app treats a null field as an absent one.
    pub fn get(&self, key: &str) -> Option<&Value<'a>> {
        self.0
            .iter()
            .find(|(name, _)| name == key)
            .map(|(_, value)| value)
            .filter(|value| **value != Value::Null)
    }

    /// Replaces the value for `key`, or adds it at the end.
    pub fn set(&mut self, key: &'static str, value: Value<'a>) {
        match self.0.iter_mut().find(|(name, _)| name == key) {
            Some((_, old)) => *old = value,
            None => self.0.push((key.into(), value)),
        }
    }

    /// Takes the value for `key` and leaves a null in its place, so that a
    /// later [`Self::set`] keeps the order of the file.
    pub fn take(&mut self, key: &str) -> Option<Value<'a>> {
        let (_, value) = self.0.iter_mut().find(|(name, _)| name == key)?;
        Some(std::mem::replace(value, Value::Null))
    }

    pub fn remove(&mut self, key: &str) -> Option<Value<'a>> {
        let index = self.0.iter().position(|(name, _)| name == key)?;
        Some(self.0.remove(index).1)
    }

    pub fn decode(bytes: &'a [u8]) -> Result<Self, Error> {
        let mut reader = Reader { bytes, position: 0 };
        let document = reader.document(0)?;
        if reader.position != bytes.len() {
            return Err(reader.error(ErrorKind::BadLength));
        }
        Ok(document)
    }

    pub fn encode(&self) -> Vec<u8> {
        let mut out = Vec::new();
        write_document(&mut out, self);
        out
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Error {
    pub kind: ErrorKind,
    /// Byte offset in the file.
    pub position: usize,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ErrorKind {
    UnexpectedEnd,
    BadLength,
    BadString,
    TooDeep,
    UnsupportedType(u8),
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self.kind {
            ErrorKind::UnexpectedEnd => write!(f, "file ends early"),
            ErrorKind::BadLength => write!(f, "length doesn't match the contents"),
            ErrorKind::BadString => write!(f, "invalid string"),
            ErrorKind::TooDeep => write!(f, "nested too deeply"),
            ErrorKind::UnsupportedType(tag) => write!(f, "unsupported BSON type {tag:#04x}"),
        }?;
        write!(f, " (at byte {})", self.position)
    }
}

impl std::error::Error for Error {}

struct Reader<'a> {
    bytes: &'a [u8],
    position: usize,
}

impl<'a> Reader<'a> {
    fn error(&self, kind: ErrorKind) -> Error {
        Error {
            kind,
            position: self.position,
        }
    }

    fn take(&mut self, count: usize) -> Result<&'a [u8], Error> {
        let taken = self.bytes[self.position..]
            .get(..count)
            .ok_or_else(|| self.error(ErrorKind::UnexpectedEnd))?;
        self.position += count;
        Ok(taken)
    }

    fn array<const N: usize>(&mut self) -> Result<[u8; N], Error> {
        let mut array = [0; N];
        array.copy_from_slice(self.take(N)?);
        Ok(array)
    }

    fn byte(&mut self) -> Result<u8, Error> {
        Ok(self.array::<1>()?[0])
    }

    fn length(&mut self) -> Result<usize, Error> {
        let length = i32::from_le_bytes(self.array()?);
        usize::try_from(length).map_err(|_| self.error(ErrorKind::BadLength))
    }

    fn c_string(&mut self) -> Result<&'a str, Error> {
        let length = self.bytes[self.position..]
            .iter()
            .position(|byte| *byte == 0)
            .ok_or_else(|| self.error(ErrorKind::UnexpectedEnd))?;
        let text = std::str::from_utf8(self.take(length)?)
            .map_err(|_| self.error(ErrorKind::BadString))?;
        self.take(1)?;
        Ok(text)
    }

    /// Reads `(key, value)` pairs up to the terminator.
    fn elements(
        &mut self,
        depth: usize,
        mut add: impl FnMut(&'a str, Value<'a>),
    ) -> Result<(), Error> {
        if depth > MAX_DEPTH {
            return Err(self.error(ErrorKind::TooDeep));
        }
        let start = self.position;
        let length = self.length()?;
        loop {
            let tag = self.byte()?;
            if tag == 0 {
                break;
            }
            let key = self.c_string()?;
            add(key, self.value(tag, depth)?);
        }
        if self.position - start != length {
            return Err(self.error(ErrorKind::BadLength));
        }
        Ok(())
    }

    fn document(&mut self, depth: usize) -> Result<Document<'a>, Error> {
        let mut entries = Vec::new();
        self.elements(depth, |key, value| entries.push((key.into(), value)))?;
        Ok(Document(entries))
    }

    fn value(&mut self, tag: u8, depth: usize) -> Result<Value<'a>, Error> {
        Ok(match tag {
            0x01 => Value::Double(f64::from_le_bytes(self.array()?)),
            0x02 => {
                let length = self.length()?;
                match self.take(length)? {
                    [text @ .., 0] => Value::String(
                        std::str::from_utf8(text)
                            .map_err(|_| self.error(ErrorKind::BadString))?
                            .into(),
                    ),
                    _ => return Err(self.error(ErrorKind::BadString)),
                }
            }
            0x03 => Value::Document(self.document(depth + 1)?),
            0x04 => {
                let mut values = Vec::new();
                self.elements(depth + 1, |_, value| values.push(value))?;
                Value::Array(values)
            }
            0x05 => {
                let length = self.length()?;
                let subtype = self.byte()?;
                Value::Binary {
                    subtype,
                    bytes: self.take(length)?.into(),
                }
            }
            0x08 => Value::Bool(self.byte()? != 0),
            0x0a => Value::Null,
            0x10 => Value::Int32(i32::from_le_bytes(self.array()?)),
            0x12 => Value::Int64(i64::from_le_bytes(self.array()?)),
            _ => return Err(self.error(ErrorKind::UnsupportedType(tag))),
        })
    }
}

/// Writes a placeholder length, the contents, and then the real length.
fn write_sized(out: &mut Vec<u8>, contents: impl FnOnce(&mut Vec<u8>)) {
    let start = out.len();
    out.extend([0; 4]);
    contents(out);
    out.push(0);
    let length = (out.len() - start) as i32;
    out[start..start + 4].copy_from_slice(&length.to_le_bytes());
}

fn write_document(out: &mut Vec<u8>, document: &Document) {
    write_sized(out, |out| {
        for (key, value) in &document.0 {
            write_element(out, key, value);
        }
    });
}

fn write_element(out: &mut Vec<u8>, key: &str, value: &Value) {
    out.push(match value {
        Value::Double(_) => 0x01,
        Value::String(_) => 0x02,
        Value::Document(_) => 0x03,
        Value::Array(_) => 0x04,
        Value::Binary { .. } => 0x05,
        Value::Bool(_) => 0x08,
        Value::Null => 0x0a,
        Value::Int32(_) => 0x10,
        Value::Int64(_) => 0x12,
    });
    out.extend(key.as_bytes());
    out.push(0);
    match value {
        Value::Double(value) => out.extend(value.to_le_bytes()),
        Value::String(value) => {
            out.extend((value.len() as i32 + 1).to_le_bytes());
            out.extend(value.as_bytes());
            out.push(0);
        }
        Value::Document(document) => write_document(out, document),
        Value::Array(values) => write_sized(out, |out| {
            for (index, value) in values.iter().enumerate() {
                write_element(out, &index.to_string(), value);
            }
        }),
        Value::Binary { subtype, bytes } => {
            out.extend((bytes.len() as i32).to_le_bytes());
            out.push(*subtype);
            out.extend(bytes.iter());
        }
        Value::Bool(value) => out.push(u8::from(*value)),
        Value::Null => {}
        Value::Int32(value) => out.extend(value.to_le_bytes()),
        Value::Int64(value) => out.extend(value.to_le_bytes()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample() -> Document<'static> {
        Document(vec![
            ("v".into(), Value::Int32(19)),
            ("b".into(), Value::Null),
            ("color".into(), Value::Int64(0xff00_0000)),
            ("text".into(), Value::String("Sapere ñ".into())),
            (
                "z".into(),
                Value::Array(vec![
                    Value::Double(1.5),
                    Value::Bool(true),
                    Value::Binary {
                        subtype: 0,
                        bytes: vec![1, 2, 3].into(),
                    },
                ]),
            ),
        ])
    }

    #[test]
    fn round_trips() {
        let bytes = sample().encode();
        assert_eq!(Document::decode(&bytes), Ok(sample()));
    }

    #[test]
    fn null_counts_as_missing() {
        assert_eq!(sample().get("b"), None);
        assert_eq!(sample().get("nope"), None);
    }

    #[test]
    fn every_truncation_is_an_error() {
        let bytes = sample().encode();
        for end in 0..bytes.len() {
            assert!(Document::decode(&bytes[..end]).is_err(), "cut at {end}");
        }
    }

    /// A damaged file must give an error or a value, never a panic.
    #[test]
    fn damaged_bytes_never_panic() {
        let bytes = sample().encode();
        for position in 0..bytes.len() {
            for replacement in 0..=255 {
                let mut damaged = bytes.clone();
                damaged[position] = replacement;
                let _ = Document::decode(&damaged);
            }
        }
    }

    #[test]
    fn deep_nesting_is_an_error() {
        let mut value = Value::Null;
        for _ in 0..MAX_DEPTH + 1 {
            value = Value::Array(vec![value]);
        }
        let bytes = Document(vec![("a".into(), value)]).encode();
        assert_eq!(
            Document::decode(&bytes).unwrap_err().kind,
            ErrorKind::TooDeep
        );
    }
}
