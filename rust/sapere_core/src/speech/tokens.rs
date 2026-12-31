//! Splits a text into the pieces that Pocket TTS knows.
//!
//! It's the unigram model of SentencePiece: of all the ways to split a text,
//! the one whose pieces are the most likely together.

use std::collections::HashMap;

/// What stands for a space in the pieces.
const SPACE: char = '▁';

/// How unlikely a character without a piece is.
const UNKNOWN: f32 = 10.0;

pub struct Tokens {
    pieces: HashMap<String, (u32, f32)>,
    /// The piece of each byte, for the characters that don't have one.
    bytes: Vec<Option<u32>>,
    longest: usize,
    lowest: f32,
}

impl Tokens {
    /// From the pieces of a model, in order, and how likely each one is.
    pub fn new(pieces: impl IntoIterator<Item = (String, f32)>) -> Self {
        let mut tokens = Self {
            pieces: HashMap::new(),
            bytes: vec![None; 256],
            longest: 1,
            lowest: 0.0,
        };
        for (number, (piece, score)) in (0..).zip(pieces) {
            let byte = piece
                .strip_prefix("<0x")
                .and_then(|piece| piece.strip_suffix('>'))
                .and_then(|digits| u8::from_str_radix(digits, 16).ok());
            if let Some(byte) = byte {
                tokens.bytes[usize::from(byte)] = Some(number);
            } else if !matches!(piece.as_str(), "" | "<unk>" | "<s>" | "</s>" | "<pad>") {
                tokens.longest = tokens.longest.max(piece.len());
                tokens.lowest = tokens.lowest.min(score);
                tokens.pieces.insert(piece, (number, score));
            }
        }
        tokens
    }

    /// The numbers of the pieces of a text.
    pub fn split(&self, text: &str) -> Vec<u32> {
        let mut spaced = String::with_capacity(text.len() + 8);
        for word in text.split_whitespace() {
            spaced.push(SPACE);
            spaced.push_str(word);
        }
        // For each byte, the best way to arrive there: its score, where its last piece starts,
        // and the number of the piece
        let mut best: Vec<Option<(f32, usize, Option<u32>)>> = vec![None; spaced.len() + 1];
        best[0] = Some((0.0, 0, None));
        for (start, letter) in spaced.char_indices() {
            let Some((score, ..)) = best[start] else {
                continue;
            };
            let mut arrive = |end: usize, score: f32, piece: Option<u32>| {
                if best[end].is_none_or(|(other, ..)| score > other) {
                    best[end] = Some((score, start, piece));
                }
            };
            let rest = &spaced[start..];
            let ends = rest
                .char_indices()
                .map(|(index, letter)| index + letter.len_utf8());
            for length in ends.take_while(|length| *length <= self.longest) {
                if let Some((number, likely)) = self.pieces.get(&rest[..length]) {
                    arrive(start + length, score + likely, Some(*number));
                }
            }
            let end = start + letter.len_utf8();
            arrive(end, score + self.lowest - UNKNOWN, None);
        }
        let mut parts = Vec::new();
        let mut end = spaced.len();
        while end > 0 {
            let Some((_, start, piece)) = best[end] else {
                break;
            };
            parts.push((start..end, piece));
            end = start;
        }
        parts
            .into_iter()
            .rev()
            .flat_map(|(range, piece)| match piece {
                Some(piece) => vec![piece],
                None => spaced.as_bytes()[range]
                    .iter()
                    .filter_map(|byte| self.bytes[usize::from(*byte)])
                    .collect(),
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tokens() -> Tokens {
        let pieces = [
            ("<unk>", 0.0),
            ("▁", -3.0),
            ("a", -2.0),
            ("b", -2.5),
            ("▁a", -2.0),
            ("ab", -4.0),
            ("▁ab", -6.0),
            ("<0xC3>", 0.0),
            ("<0xB1>", 0.0),
        ];
        Tokens::new(pieces.map(|(piece, score)| (piece.to_owned(), score)))
    }

    #[test]
    fn takes_the_most_likely_pieces() {
        // "▁a" and "b" together are more likely than "▁ab"
        assert_eq!(tokens().split("ab"), [4, 3]);
        assert_eq!(tokens().split(" a  a "), [4, 4]);
        assert!(tokens().split("  ").is_empty());
    }

    #[test]
    fn spells_what_it_does_not_know() {
        assert_eq!(tokens().split("añ"), [4, 7, 8]);
    }
}
