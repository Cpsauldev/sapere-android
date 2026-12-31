//! What to say for a text: its sentences, and how each one is read.

use std::ops::Range;

use unicode_normalization::UnicodeNormalization;

use super::numbers::{Words, feminine_spanish, roman, shorten_german, shorten_spanish};

/// Shorter sentences go together with the next one, because the models read them worse.
const FEW: usize = 60;

/// Longer sentences are split, so that the voice doesn't take long to start.
const MANY: usize = 220;

/// They end in a dot that isn't the one of the sentence. What they mean is
/// empty if a model reads them well.
fn abbreviations(language: &str) -> &'static [(&'static str, &'static str)] {
    match language {
        "es" => &[
            ("Sr.", "señor"),
            ("Sra.", "señora"),
            ("Srta.", "señorita"),
            ("Sres.", "señores"),
            ("Dr.", "doctor"),
            ("Dra.", "doctora"),
            ("D.", "don"),
            ("Dña.", "doña"),
            ("Ud.", "usted"),
            ("Uds.", "ustedes"),
            ("Vd.", "usted"),
            ("Vds.", "ustedes"),
            ("pág.", "página"),
            ("págs.", "páginas"),
            ("cap.", "capítulo"),
            ("núm.", "número"),
            ("p. ej.", "por ejemplo"),
            ("etc.", "etcétera"),
            ("Sto.", "santo"),
            ("Sta.", "santa"),
        ],
        "de" => &[
            ("z. B.", "zum Beispiel"),
            ("z.B.", "zum Beispiel"),
            ("d. h.", "das heißt"),
            ("d.h.", "das heißt"),
            ("Dr.", "Doktor"),
            ("Nr.", "Nummer"),
            ("Hr.", "Herr"),
            ("Fr.", "Frau"),
            ("bzw.", "beziehungsweise"),
            ("usw.", "und so weiter"),
            ("St.", "Sankt"),
            ("Prof.", "Professor"),
            ("ca.", "circa"),
            ("vgl.", "vergleiche"),
        ],
        "fr" => &[
            ("M.", "monsieur"),
            ("MM.", "messieurs"),
            ("Mme", "madame"),
            ("Mmes", "mesdames"),
            ("Mlle", "mademoiselle"),
            ("Dr", "docteur"),
            ("etc.", "et cetera"),
            ("p. ex.", "par exemple"),
            ("chap.", "chapitre"),
        ],
        "en" => &[
            ("Mr.", "Mister"),
            ("Mrs.", "Missus"),
            ("Ms.", "Miss"),
            ("Dr.", "Doctor"),
            ("Prof.", "Professor"),
            ("St.", "Saint"),
            ("e.g.", "for example"),
            ("i.e.", "that is"),
            ("etc.", "et cetera"),
            ("vs.", "versus"),
            ("Capt.", "Captain"),
            ("Mr", "Mister"),
            ("Mrs", "Missus"),
        ],
        _ => &[],
    }
}

fn is_end(letter: char) -> bool {
    matches!(
        letter,
        '.' | '!' | '?' | '…' | '。' | '！' | '？' | '।' | '؟'
    )
}

/// Without a space after them.
fn is_wide_end(letter: char) -> bool {
    matches!(letter, '。' | '！' | '？')
}

fn is_closing(letter: char) -> bool {
    matches!(
        letter,
        '"' | '\'' | '»' | '”' | '’' | ')' | ']' | '“' | '«' | '」' | '』' | '›'
    )
}

/// Whether the dot at the end of `before` isn't the end of a sentence.
fn ends_in_abbreviation(before: &str, language: &str) -> bool {
    let is_whole = |start: usize| {
        let previous = before[..start].chars().next_back();
        previous.is_none_or(|letter| !letter.is_alphanumeric())
    };
    if abbreviations(language)
        .iter()
        .any(|(short, _)| before.ends_with(short) && is_whole(before.len() - short.len()))
    {
        return true;
    }
    let before = before.strip_suffix('.').unwrap_or(before);
    let word = before
        .rsplit(|letter: char| !letter.is_alphanumeric())
        .next()
        .unwrap_or("");
    let mut letters = word.chars();
    match (letters.next(), letters.next()) {
        // An initial
        (Some(letter), None) if letter.is_uppercase() => true,
        // An ordinal
        (Some(_), _) if language == "de" => {
            word.len() <= 2 && word.bytes().all(|byte| byte.is_ascii_digit())
        }
        _ => false,
    }
}

/// Where each sentence ends, in bytes.
fn ends(text: &str, language: &str) -> Vec<usize> {
    let mut ends = Vec::new();
    let mut letters = text.char_indices().peekable();
    while let Some((start, letter)) = letters.next() {
        if !is_end(letter) {
            continue;
        }
        let mut end = start + letter.len_utf8();
        let mut count = 1;
        let mut is_wide = is_wide_end(letter);
        while let Some((_, next)) = letters.next_if(|(_, next)| is_end(*next) || is_closing(*next))
        {
            is_wide |= is_wide_end(next);
            end += next.len_utf8();
            count += 1;
        }
        let rest = &text[end..];
        let next = rest.trim_start();
        if next.is_empty() {
            break;
        }
        // What the narrator says after someone talks belongs to the same sentence
        let first = next.chars().find(|letter| letter.is_alphanumeric());
        let goes_on = first.is_some_and(char::is_lowercase);
        let is_spaced = next.len() < rest.len();
        let is_dot = letter == '.' && count == 1;
        if is_wide
            || is_spaced && !goes_on && !(is_dot && ends_in_abbreviation(&text[..end], language))
        {
            ends.push(text.len() - next.len());
        }
    }
    ends.push(text.len());
    ends
}

/// Splits what is too long after a comma or, without one, between words.
fn split_long(text: &str, start: usize, end: usize, parts: &mut Vec<Range<usize>>) {
    let mut start = start;
    while text[start..end].chars().count() > MANY {
        let part = &text[start..end];
        let limit = part
            .char_indices()
            .nth(MANY)
            .map_or(part.len(), |(index, _)| index);
        let part = &part[..limit];
        let after = |found: Option<usize>| {
            found
                .map(|index| index + 1)
                .filter(|index| *index > part.len() / 3)
        };
        let is_pause = |letter: char| matches!(letter, ',' | ';' | ':');
        // Followed by a space, because numbers can have them
        let pause = part
            .match_indices(' ')
            .rev()
            .find(|(index, _)| part[..*index].ends_with(is_pause));
        let length = after(pause.map(|(index, _)| index))
            .or_else(|| after(part.rfind(' ')))
            .unwrap_or(part.len());
        parts.push(start..start + length);
        start += length;
    }
    parts.push(start..end);
}

/// The parts of a paragraph that are said one after the other, in bytes.
/// Together they're the whole text.
pub fn split(text: &str, language: &str) -> Vec<Range<usize>> {
    let mut joined: Vec<Range<usize>> = Vec::new();
    let mut start = 0;
    for end in ends(text, language) {
        let length = text[start..end].chars().count();
        match joined.last_mut() {
            Some(last) => {
                let before = text[last.clone()].chars().count();
                if before.min(length) < FEW && before + length <= MANY {
                    last.end = end;
                } else {
                    joined.push(start..end);
                }
            }
            None => joined.push(start..end),
        }
        start = end;
    }
    let mut parts = Vec::new();
    for part in joined {
        split_long(text, part.start, part.end, &mut parts);
    }
    parts.retain(|part| !part.is_empty());
    parts
}

/// How a text is read. Empty if there is nothing to say.
pub fn prepare(text: &str, language: &str) -> String {
    let clean = simplify(text);
    if !clean.chars().any(char::is_alphanumeric) {
        return String::new();
    }
    let spoken = match Words::of(language) {
        Some(words) => Reader {
            words,
            language,
            text: &clean,
            position: 0,
            output: String::new(),
        }
        .read(),
        None => clean,
    };
    let mut spoken: String = spoken.nfkc().collect();
    if !spoken.ends_with(|letter: char| {
        letter.is_ascii_punctuation() || is_end(letter) || is_closing(letter)
    }) {
        spoken.push('.');
    }
    spoken
}

/// A dash that separates what someone says, or a part of a sentence. It's read as a pause.
fn is_dash(letter: char, before: Option<char>, after: Option<char>) -> bool {
    let is_digit = |letter: Option<char>| letter.is_some_and(|letter| letter.is_ascii_digit());
    let is_space = |letter: Option<char>| letter.is_none_or(char::is_whitespace);
    match letter {
        '–' | '—' | '―' => !(is_digit(before) && is_digit(after)),
        '-' => is_space(before) && is_space(after),
        _ => false,
    }
}

/// Removes what isn't read, and writes the rest with the symbols that the models know.
fn simplify(text: &str) -> String {
    let mut output = String::with_capacity(text.len());
    let mut letters = text.chars().peekable();
    let mut before = None;
    // The last pause is of a dash, so another symbol can take its place
    let mut is_dashed = false;
    while let Some(letter) = letters.next() {
        let is_dash = is_dash(letter, before, letters.peek().copied());
        before = Some(letter);
        if is_dash {
            output.truncate(output.trim_end().len());
            if output.ends_with(char::is_alphanumeric) || output.ends_with(['"', '\'', ')', '»']) {
                output.push(',');
                is_dashed = true;
            }
            output.push(' ');
            continue;
        }
        if is_dashed && !letter.is_whitespace() {
            is_dashed = false;
            if is_end(letter) || matches!(letter, ',' | ';' | ':') {
                output.truncate(output.trim_end().len() - 1);
            }
        }
        match letter {
            // Invisible ones
            '\u{ad}' | '\u{200b}'..='\u{200f}' | '\u{2060}' | '\u{feff}' => {}
            '–' | '‑' | '—' | '―' | '−' => output.push('-'),
            '“' | '”' | '„' | '‟' => output.push('"'),
            '‘' | '’' | '‚' | '´' | '`' => output.push('\''),
            '_' | '[' | ']' | '|' | '/' | '#' | '→' | '←' | '*' | '<' | '>' | '{' | '}' | '~'
            | '^' | '•' | '\\' => {
                output.push(' ');
            }
            '\u{2600}'..='\u{27bf}' | '\u{1f000}'..='\u{1faff}' | '©' | '®' | '™' => {}
            letter if letter.is_whitespace() && !matches!(letter, '\u{a0}' | '\u{202f}') => {
                if !output.ends_with(' ') {
                    output.push(' ');
                }
            }
            letter => output.push(letter),
        }
    }
    output
        .trim_matches(|letter: char| letter.is_whitespace() || matches!(letter, '-' | ','))
        .to_owned()
}

/// Goes through a text and writes the numbers and abbreviations as words.
struct Reader<'a> {
    words: Words,
    language: &'a str,
    text: &'a str,
    position: usize,
    output: String,
}

impl<'a> Reader<'a> {
    fn rest(&self) -> &'a str {
        &self.text[self.position..]
    }

    fn read(mut self) -> String {
        if let Some(number) = roman(self.text.trim_end_matches('.')) {
            return self.words.number(number);
        }
        while let Some(letter) = self.rest().chars().next() {
            let previous = self.text[..self.position].chars().next_back();
            let is_start = previous.is_none_or(|letter| !letter.is_alphanumeric());
            if is_start
                && (self.read_money()
                    || self.read_number()
                    || self.read_roman()
                    || self.read_abbreviation())
            {
                continue;
            }
            self.output.push(match letter {
                '\u{a0}' | '\u{202f}' => ' ',
                letter => letter,
            });
            self.position += letter.len_utf8();
        }
        self.output
    }

    fn say(&mut self, words: &str, length: usize) -> bool {
        // "A4" and "3D" are read apart
        self.output.push_str(words);
        self.position += length;
        if self.rest().starts_with(char::is_alphanumeric) {
            self.output.push(' ');
        }
        true
    }

    fn read_abbreviation(&mut self) -> bool {
        let rest = self.rest();
        let found = abbreviations(self.language).iter().find(|(short, _)| {
            rest.strip_prefix(short).is_some_and(|after| {
                let is_whole =
                    !after.starts_with(|letter: char| letter.is_alphanumeric() || letter == '.');
                // An initial can be of a name, and a word can be at the end of a sentence
                let is_title = short.len() > 2
                    || after.trim_start().starts_with(char::is_uppercase) && !after.is_empty();
                is_whole && is_title
            })
        });
        let Some((short, words)) = found else {
            return false;
        };
        let is_last = rest[short.len()..].trim_start().is_empty();
        self.say(words, short.len());
        if is_last && short.ends_with('.') {
            self.output.push('.');
        }
        true
    }

    /// The number of a chapter, a century, and so on.
    fn read_roman(&mut self) -> bool {
        const BEFORE: [&str; 22] = [
            "capítulo",
            "parte",
            "libro",
            "tomo",
            "volumen",
            "siglo",
            "siglos",
            "acto",
            "escena",
            "chapter",
            "part",
            "book",
            "volume",
            "act",
            "scene",
            "chapitre",
            "partie",
            "livre",
            "tome",
            "kapitel",
            "teil",
            "band",
        ];
        let rest = self.rest();
        let length = rest
            .bytes()
            .take_while(|byte| b"IVXLCDM".contains(byte))
            .count();
        let Some(number) = roman(&rest[..length]) else {
            return false;
        };
        let after = &rest[length..];
        // "Le" isn't the fiftieth
        if self.words == Words::French && length > 1 {
            for ending in ["ème", "e"] {
                if let Some(next) = after.strip_prefix(ending)
                    && !next.starts_with(char::is_alphanumeric)
                {
                    let words = french_ordinal(&self.words.number(number));
                    return self.say(&words, length + ending.len());
                }
            }
        }
        let before = self.text[..self.position].trim_end();
        let before = before
            .rsplit(|letter: char| !letter.is_alphanumeric())
            .next()
            .unwrap_or("");
        if after.starts_with(char::is_alphanumeric)
            || !BEFORE.contains(&before.to_lowercase().as_str())
        {
            return false;
        }
        let words = self.words.number(number);
        self.say(&words, length)
    }

    /// "$20", with the symbol first.
    fn read_money(&mut self) -> bool {
        let rest = self.rest();
        let Some(symbol) = rest
            .chars()
            .next()
            .filter(|symbol| currency(*symbol, self.words).is_some())
        else {
            return false;
        };
        let after = &rest[symbol.len_utf8()..];
        let number = after.trim_start();
        let Some((amount, length)) = Amount::parse(number, self.words) else {
            return false;
        };
        let words = self.money(&amount, symbol);
        self.say(&words, rest.len() - number.len() + length)
    }

    fn money(&self, amount: &Amount, symbol: char) -> String {
        let [one, many] = currency(symbol, self.words).unwrap_or_default();
        let whole = self.words.whole(&amount.whole);
        let whole = match self.words {
            // The pound is feminine
            Words::Spanish if symbol == '£' => feminine_spanish(&whole),
            Words::Spanish => shorten_spanish(&whole),
            Words::German => shorten_german(&whole),
            Words::French if symbol == '£' && whole == "un" => "une".to_owned(),
            Words::French | Words::English => whole,
        };
        let name = if amount.whole == "1" { one } else { many };
        let cents = match amount.decimals.len() {
            2 => amount.decimals.parse().unwrap_or(0),
            _ => 0,
        };
        if cents == 0 {
            if amount.decimals.trim_end_matches('0').is_empty() {
                return format!("{whole} {name}");
            }
            return format!("{} {many}", self.decimal(amount));
        }
        let cents = self.words.number(cents);
        match self.words {
            Words::Spanish => format!("{whole} {name} con {cents}"),
            Words::English => format!("{whole} {name} and {cents}"),
            Words::German | Words::French => format!("{whole} {name} {cents}"),
        }
    }

    fn decimal(&self, amount: &Amount) -> String {
        let whole = self.words.whole(&amount.whole);
        if amount.decimals.is_empty() {
            return whole;
        }
        let point = match self.words {
            Words::Spanish if amount.has_point => "punto",
            Words::Spanish => "coma",
            Words::German => "Komma",
            Words::French => "virgule",
            Words::English => "point",
        };
        // "3,14" is read as "tres coma catorce"
        let is_read_whole = matches!(self.words, Words::Spanish | Words::French)
            && amount.decimals.len() <= 2
            && !amount.decimals.starts_with('0');
        let decimals = if is_read_whole {
            self.words.whole(&amount.decimals)
        } else {
            self.words.digits(&amount.decimals)
        };
        format!("{whole} {point} {decimals}")
    }

    fn read_number(&mut self) -> bool {
        let rest = self.rest();
        if self.read_time() {
            return true;
        }
        let Some((amount, length)) = Amount::parse(rest, self.words) else {
            return false;
        };
        let after = &rest[length..];
        let next = after.trim_start();
        let gap = after.len() - next.len();

        if let Some(symbol) = next.chars().next() {
            if symbol == '%' {
                let percent = match self.words {
                    Words::Spanish => "por ciento",
                    Words::German => "Prozent",
                    Words::French => "pour cent",
                    Words::English => "percent",
                };
                let words = format!("{} {percent}", self.decimal(&amount));
                return self.say(&words, length + gap + 1);
            }
            if currency(symbol, self.words).is_some()
                && !next[symbol.len_utf8()..].starts_with(|letter: char| letter.is_ascii_digit())
            {
                let words = self.money(&amount, symbol);
                return self.say(&words, length + gap + symbol.len_utf8());
            }
        }
        if !amount.decimals.is_empty() {
            let words = self.decimal(&amount);
            return self.say(&words, length);
        }
        if let Some((words, ending)) = self.ordinal(&amount, after) {
            return self.say(&words, length + ending);
        }
        if let Some(year) = amount.year() {
            let mut words = self.words.year(year);
            // "1939-1945"
            if let Some(last) = after.strip_prefix('-')
                && let Some((second, second_length)) = Amount::parse(last, self.words)
                && let Some(second_year) = second.year()
            {
                let until = match self.words {
                    Words::Spanish => "a",
                    Words::German => "bis",
                    Words::French => "à",
                    Words::English => "to",
                };
                words = format!("{words} {until} {}", self.words.year(second_year));
                return self.say(&words, length + 1 + second_length);
            }
            return self.say(&words, length);
        }
        let mut words = self.words.whole(&amount.whole);
        let is_before_word = gap == 1 && next.starts_with(char::is_alphabetic);
        let noun = next
            .split(|letter: char| !letter.is_alphabetic())
            .next()
            .unwrap_or("");
        match self.words {
            Words::Spanish if is_before_word && !SPANISH_LINKS.contains(&noun) => {
                let is_feminine =
                    noun.ends_with("as") && !noun.ends_with("días") && !noun.ends_with("mas")
                        || amount.whole == "1" && noun.ends_with('a') && noun != "día";
                words = if is_feminine {
                    feminine_spanish(&words)
                } else {
                    shorten_spanish(&words)
                };
            }
            Words::German if is_before_word && noun == "Uhr" => words = shorten_german(&words),
            _ => {}
        }
        self.say(&words, length)
    }

    /// "8:30", or "8h30" in French.
    fn read_time(&mut self) -> bool {
        let rest = self.rest();
        let hours = rest.bytes().take_while(u8::is_ascii_digit).count();
        if !(1..=2).contains(&hours) {
            return false;
        }
        let after = &rest[hours..];
        let is_french = self.words == Words::French;
        let Some(minutes) = after
            .strip_prefix(':')
            .or_else(|| after.strip_prefix('h').filter(|_| is_french))
        else {
            return false;
        };
        let digits = minutes.bytes().take_while(u8::is_ascii_digit).count();
        let next = &minutes[digits..];
        let is_clock = digits == 2
            && !next.starts_with(|letter: char| letter.is_alphanumeric() || letter == ':');
        let (Ok(hour), Ok(minute)) = (
            rest[..hours].parse::<u64>(),
            minutes[..digits].parse::<u64>(),
        ) else {
            return false;
        };
        if !is_clock || hour > 24 || minute > 59 {
            return false;
        }
        let length = hours + 1 + digits;
        let hour_words = self.words.number(hour);
        let minute_words = self.words.number(minute);
        let has_uhr = next.trim_start().starts_with("Uhr");
        let words = match (self.words, minute) {
            (Words::Spanish, 0) => feminine_spanish(&hour_words),
            (Words::Spanish, 15) if hour <= 12 => {
                format!("{} y cuarto", feminine_spanish(&hour_words))
            }
            (Words::Spanish, 30) if hour <= 12 => {
                format!("{} y media", feminine_spanish(&hour_words))
            }
            (Words::Spanish, _) if hour <= 12 => {
                format!("{} y {minute_words}", feminine_spanish(&hour_words))
            }
            (Words::Spanish, _) => format!("{} {minute_words}", feminine_spanish(&hour_words)),
            (Words::English, 0) => format!("{hour_words} o'clock"),
            (Words::English, 1..10) => format!("{hour_words} oh {minute_words}"),
            (Words::English, _) => format!("{hour_words} {minute_words}"),
            (Words::German, 0) => format!("{} Uhr", shorten_german(&hour_words)),
            (Words::German, _) => format!("{} Uhr {minute_words}", shorten_german(&hour_words)),
            (Words::French, _) => {
                let hour_words = if hour_words.ends_with("un") {
                    format!("{hour_words}e")
                } else {
                    hour_words
                };
                let name = if hour < 2 { "heure" } else { "heures" };
                if minute == 0 {
                    format!("{hour_words} {name}")
                } else {
                    format!("{hour_words} {name} {minute_words}")
                }
            }
        };
        let skipped = if self.words == Words::German && has_uhr {
            next.len() - next.trim_start().len() + "Uhr".len()
        } else {
            0
        };
        self.say(&words, length + skipped)
    }

    /// The words, and how long what comes after the digits is.
    fn ordinal(&self, amount: &Amount, after: &str) -> Option<(String, usize)> {
        let number: u64 = amount.whole.parse().ok()?;
        let ends = |ending: &str| {
            after
                .strip_prefix(ending)
                .is_some_and(|next| !next.starts_with(char::is_alphanumeric))
        };
        match self.words {
            Words::Spanish => {
                const ORDINALS: [&str; 11] = [
                    "", "primer", "segund", "tercer", "cuart", "quint", "sext", "séptim", "octav",
                    "noven", "décim",
                ];
                let ending = [".º", ".ª", "º", "ª", ".°", "°"]
                    .into_iter()
                    .find(|ending| after.starts_with(ending))?;
                // It's also the sign of degrees
                if ending == "°" {
                    return None;
                }
                let letter = if ending.ends_with('ª') { 'a' } else { 'o' };
                let words = match ORDINALS.get(usize::try_from(number).ok()?) {
                    Some(start) if number > 0 => format!("{start}{letter}"),
                    _ => self.words.number(number),
                };
                Some((words, ending.len()))
            }
            Words::French => {
                if number == 1 {
                    let (ending, words) =
                        [("er", "premier"), ("re", "première"), ("ère", "première")]
                            .into_iter()
                            .find(|(ending, _)| ends(ending))?;
                    return Some((words.to_owned(), ending.len()));
                }
                let ending = ["ème", "e"].into_iter().find(|ending| ends(ending))?;
                Some((french_ordinal(&self.words.number(number)), ending.len()))
            }
            Words::English => {
                let ending = ["st", "nd", "rd", "th"]
                    .into_iter()
                    .find(|ending| ends(ending))?;
                Some((english_ordinal(&self.words.number(number)), ending.len()))
            }
            Words::German => {
                const MONTHS: [&str; 12] = [
                    "Januar",
                    "Februar",
                    "März",
                    "April",
                    "Mai",
                    "Juni",
                    "Juli",
                    "August",
                    "September",
                    "Oktober",
                    "November",
                    "Dezember",
                ];
                let month = after.strip_prefix('.')?.trim_start();
                if number > 31 || !MONTHS.iter().any(|name| month.starts_with(name)) {
                    return None;
                }
                let words = match number {
                    1 => "ersten".to_owned(),
                    3 => "dritten".to_owned(),
                    7 => "siebten".to_owned(),
                    8 => "achten".to_owned(),
                    0..20 => format!("{}ten", self.words.number(number)),
                    _ => format!("{}sten", self.words.number(number)),
                };
                Some((words, 1))
            }
        }
    }
}

/// Words that aren't what is counted.
const SPANISH_LINKS: [&str; 14] = [
    "de", "del", "y", "o", "u", "a", "al", "en", "por", "con", "es", "que", "para", "el",
];

fn french_ordinal(number: &str) -> String {
    let start = match number {
        "un" => return "premier".to_owned(),
        number if number.ends_with("cinq") => format!("{number}u"),
        number if number.ends_with("neuf") => format!("{}v", &number[..number.len() - 1]),
        number => number.trim_end_matches(['e', 's']).to_owned(),
    };
    format!("{start}ième")
}

fn english_ordinal(number: &str) -> String {
    const SPECIAL: [(&str, &str); 7] = [
        ("one", "first"),
        ("two", "second"),
        ("three", "third"),
        ("five", "fifth"),
        ("eight", "eighth"),
        ("nine", "ninth"),
        ("twelve", "twelfth"),
    ];
    for (ending, ordinal) in SPECIAL {
        if let Some(start) = number.strip_suffix(ending) {
            return format!("{start}{ordinal}");
        }
    }
    match number.strip_suffix('y') {
        Some(start) => format!("{start}ieth"),
        None => format!("{number}th"),
    }
}

/// One and several.
fn currency(symbol: char, words: Words) -> Option<[&'static str; 2]> {
    Some(match (symbol, words) {
        ('€', Words::German) => ["Euro", "Euro"],
        ('€', _) => ["euro", "euros"],
        ('$', Words::Spanish) => ["dólar", "dólares"],
        ('$', Words::German) => ["Dollar", "Dollar"],
        ('$', _) => ["dollar", "dollars"],
        ('£', Words::Spanish) => ["libra", "libras"],
        ('£', Words::German) => ["Pfund", "Pfund"],
        ('£', Words::French) => ["livre", "livres"],
        ('£', Words::English) => ["pound", "pounds"],
        _ => return None,
    })
}

/// A number as it's written, without what separates the thousands.
struct Amount {
    whole: String,
    decimals: String,
    is_grouped: bool,
    /// In a language that usually has a comma.
    has_point: bool,
}

impl Amount {
    /// The number at the start of `text`, and how long it is.
    fn parse(text: &str, words: Words) -> Option<(Self, usize)> {
        let count = |text: &str| text.bytes().take_while(u8::is_ascii_digit).count();
        let mut length = count(text);
        if length == 0 {
            return None;
        }
        let mut amount = Self {
            whole: text[..length].to_owned(),
            decimals: String::new(),
            is_grouped: false,
            has_point: false,
        };
        let is_group = |separator: char| match words {
            Words::English => separator == ',',
            Words::Spanish | Words::German => matches!(separator, '.' | '\u{a0}' | '\u{202f}'),
            Words::French => matches!(separator, '\u{a0}' | '\u{202f}'),
        };
        if length <= 3 {
            while let Some(separator) = text[length..].chars().next().filter(|next| is_group(*next))
            {
                let group = &text[length + separator.len_utf8()..];
                if count(group) != 3 {
                    break;
                }
                amount.whole.push_str(&group[..3]);
                amount.is_grouped = true;
                length += separator.len_utf8() + 3;
            }
        }
        let next = text[length..].chars().next();
        let is_point = next == Some('.') && (words == Words::English || words == Words::Spanish);
        if is_point || next == Some(',') && words != Words::English {
            let decimals = count(&text[length + 1..]);
            // "1.2.3" isn't one
            let after = text[length + 1 + decimals..].strip_prefix('.');
            if decimals > 0 && !after.is_some_and(|after| count(after) > 0) {
                text[length + 1..][..decimals].clone_into(&mut amount.decimals);
                amount.has_point = is_point;
                length += 1 + decimals;
            }
        }
        Some((amount, length))
    }

    fn year(&self) -> Option<u64> {
        let is_year = self.whole.len() == 4 && !self.is_grouped && self.decimals.is_empty();
        self.whole
            .parse()
            .ok()
            .filter(|year| is_year && (1100..2100).contains(year))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn parts<'a>(text: &'a str, language: &str) -> Vec<&'a str> {
        split(text, language)
            .into_iter()
            .map(|part| &text[part])
            .collect()
    }

    #[test]
    fn splits_sentences() {
        let first =
            "El Sr. Pérez y la Dra. Gómez llegaron a las ocho de la mañana al J. R. Hotel. ";
        let second =
            "—¿Qué hacen aquí? —preguntó ella, sin levantar la vista del periódico de ayer.";
        let text = format!("{first}{second}");
        assert_eq!(parts(&text, "es"), [first, second]);
        assert_eq!(parts("No. Sí. Quizá.", "es"), ["No. Sí. Quizá."]);
        assert!(parts("", "es").is_empty());
        let german =
            "Er wurde am 3. Mai in einem kleinen Dorf in den Bergen geboren, wie sein Vater.";
        assert_eq!(parts(german, "de"), [german]);
    }

    #[test]
    fn splits_long_sentences_without_losing_anything() {
        let text = "ñandú, cigüeña y pingüino con 1.000 amigos; ".repeat(20);
        let parts = parts(&text, "es");
        assert_eq!(parts.concat(), text);
        assert!(parts.iter().all(|part| part.chars().count() <= MANY));
        assert!(parts[0].ends_with("; ") || parts[0].ends_with(", "));
        let word = "a".repeat(500);
        assert_eq!(super::split(&word, "es").len(), 3);
    }

    fn check(language: &str, expected: &[(&str, &str)]) {
        for (text, spoken) in expected {
            assert_eq!(prepare(text, language), *spoken);
        }
    }

    #[test]
    fn reads_numbers_in_spanish() {
        check(
            "es",
            &[
                (
                    "A las 8:30 pagó 143,50 € en 1998.",
                    "A las ocho y media pagó ciento cuarenta y tres euros con cincuenta en mil novecientos noventa y ocho.",
                ),
                (
                    "Tenía 21 libros, 200 páginas y 1 gata",
                    "Tenía veintiún libros, doscientas páginas y una gata.",
                ),
                (
                    "El 1 de mayo de 1.250.000 personas",
                    "El uno de mayo de un millón doscientas cincuenta mil personas.",
                ),
                (
                    "A las 1:05 o a las 21:15",
                    "A las una y cinco o a las veintiuna quince.",
                ),
                ("Capítulo XIV", "Capítulo catorce."),
                ("IV", "cuatro."),
                (
                    "El Sr. Gil, el 1.º del 25 %, etc.",
                    "El señor Gil, el primero del veinticinco por ciento, etcétera.",
                ),
                ("—Hola —dijo.", "Hola, dijo."),
                (
                    "—¿Hoy? —preguntó él—. Sí - o no –dijo–, quizá.",
                    "¿Hoy? preguntó él. Sí, o no, dijo, quizá.",
                ),
                (
                    "Guerra de 1936–1939",
                    "Guerra de mil novecientos treinta y seis a mil novecientos treinta y nueve.",
                ),
                (
                    "Mide 3,14 y pesa 2.5",
                    "Mide tres coma catorce y pesa dos punto cinco.",
                ),
                ("***", ""),
            ],
        );
    }

    #[test]
    fn reads_numbers_in_german() {
        check(
            "de",
            &[
                (
                    "Im Jahr 1998 kaufte er 25 Bücher für 143 €.",
                    "Im Jahr neunzehnhundertachtundneunzig kaufte er fünfundzwanzig Bücher für einhundertdreiundvierzig Euro.",
                ),
                (
                    "Am 3. Mai um 8:30 Uhr",
                    "Am dritten Mai um acht Uhr dreißig.",
                ),
                (
                    "Um 1 Uhr, z. B. 1.500 Mal",
                    "Um ein Uhr, zum Beispiel eintausendfünfhundert Mal.",
                ),
            ],
        );
    }

    #[test]
    fn reads_numbers_in_french() {
        check(
            "fr",
            &[
                (
                    "Le 1er mai 1998, à 8h30",
                    "Le premier mai mille neuf cent quatre-vingt-dix-huit, à huit heures trente.",
                ),
                (
                    "Au XIXe siècle, M. Seguin",
                    "Au dix-neuvième siècle, monsieur Seguin.",
                ),
                (
                    "Le 9e jour, 12\u{202f}000 €",
                    "Le neuvième jour, douze mille euros.",
                ),
            ],
        );
    }

    #[test]
    fn reads_numbers_in_english() {
        check(
            "en",
            &[
                (
                    "In 1998 Mr. Smith paid $1,143.50.",
                    "In nineteen ninety-eight Mister Smith paid one thousand one hundred and forty-three dollars and fifty.",
                ),
                (
                    "The 21st and the 12th, at 7:05",
                    "The twenty-first and the twelfth, at seven oh five.",
                ),
                (
                    "Chapter IV: I am 3.5 years old",
                    "Chapter four: I am three point five years old.",
                ),
            ],
        );
    }

    #[test]
    fn leaves_digits_in_other_languages() {
        assert_eq!(prepare("Sono 25", "it"), "Sono 25.");
    }
}
