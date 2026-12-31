//! Numbers in words, because the voice model often reads the digits wrong.

/// The languages with words here. In the others the digits stay as they are.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Words {
    Spanish,
    German,
    French,
    English,
}

/// Larger ones are read digit by digit.
const MOST: u64 = 999_999_999;

impl Words {
    pub fn of(language: &str) -> Option<Self> {
        match language {
            "es" => Some(Self::Spanish),
            "de" => Some(Self::German),
            "fr" => Some(Self::French),
            "en" => Some(Self::English),
            _ => None,
        }
    }

    pub fn number(self, number: u64) -> String {
        match self {
            Self::Spanish => spanish(number),
            Self::German => german(number),
            Self::French => french(number),
            Self::English => english(number),
        }
    }

    /// Reads a year as people say it, which only is different in some languages.
    pub fn year(self, year: u64) -> String {
        let (century, rest) = (year / 100, year % 100);
        match self {
            Self::German if (11..20).contains(&century) => {
                let rest = if rest == 0 {
                    String::new()
                } else {
                    german(rest)
                };
                format!("{}hundert{rest}", german(century))
            }
            Self::English if (11..20).contains(&century) || (2010..2100).contains(&year) => {
                match rest {
                    0 => format!("{} hundred", english(century)),
                    1..10 => format!("{} oh {}", english(century), english(rest)),
                    _ => format!("{} {}", english(century), english(rest)),
                }
            }
            _ => self.number(year),
        }
    }

    /// Reads the digits of a number, such as the ones after the decimal point.
    pub fn digits(self, digits: &str) -> String {
        let words: Vec<_> = digits
            .bytes()
            .filter(u8::is_ascii_digit)
            .map(|digit| self.number((digit - b'0').into()))
            .collect();
        words.join(" ")
    }

    /// Reads a whole number that is written with digits only.
    pub fn whole(self, digits: &str) -> String {
        match digits.parse() {
            Ok(number) if number <= MOST && (digits == "0" || !digits.starts_with('0')) => {
                self.number(number)
            }
            _ => self.digits(digits),
        }
    }
}

const SPANISH: [&str; 30] = [
    "cero",
    "uno",
    "dos",
    "tres",
    "cuatro",
    "cinco",
    "seis",
    "siete",
    "ocho",
    "nueve",
    "diez",
    "once",
    "doce",
    "trece",
    "catorce",
    "quince",
    "dieciséis",
    "diecisiete",
    "dieciocho",
    "diecinueve",
    "veinte",
    "veintiuno",
    "veintidós",
    "veintitrés",
    "veinticuatro",
    "veinticinco",
    "veintiséis",
    "veintisiete",
    "veintiocho",
    "veintinueve",
];
const SPANISH_TENS: [&str; 10] = [
    "",
    "",
    "",
    "treinta",
    "cuarenta",
    "cincuenta",
    "sesenta",
    "setenta",
    "ochenta",
    "noventa",
];
const SPANISH_HUNDREDS: [&str; 10] = [
    "",
    "ciento",
    "doscientos",
    "trescientos",
    "cuatrocientos",
    "quinientos",
    "seiscientos",
    "setecientos",
    "ochocientos",
    "novecientos",
];

/// "Uno" is shorter before what is counted.
pub fn shorten_spanish(number: &str) -> String {
    if let Some(start) = number.strip_suffix("veintiuno") {
        return format!("{start}veintiún");
    }
    match number.strip_suffix("uno") {
        Some(start) => format!("{start}un"),
        None => number.to_owned(),
    }
}

pub fn feminine_spanish(number: &str) -> String {
    let words = number.split(' ').map(|word| {
        if word.ends_with("cientos") || word == "quinientos" {
            format!("{}as", &word[..word.len() - 2])
        } else {
            word.to_owned()
        }
    });
    let words: Vec<_> = words.collect();
    let number = words.join(" ");
    match number.strip_suffix("uno") {
        Some(start) => format!("{start}una"),
        None => number,
    }
}

fn spanish(number: u64) -> String {
    let after = |rest: u64| {
        if rest == 0 {
            String::new()
        } else {
            format!(" {}", spanish(rest))
        }
    };
    match number {
        0..30 => SPANISH[number as usize].to_owned(),
        30..100 if number.is_multiple_of(10) => SPANISH_TENS[number as usize / 10].to_owned(),
        30..100 => format!(
            "{} y {}",
            SPANISH_TENS[number as usize / 10],
            spanish(number % 10)
        ),
        100 => "cien".to_owned(),
        101..1000 => format!(
            "{}{}",
            SPANISH_HUNDREDS[number as usize / 100],
            after(number % 100)
        ),
        1000..2000 => format!("mil{}", after(number % 1000)),
        2000..1_000_000 => {
            format!(
                "{} mil{}",
                shorten_spanish(&spanish(number / 1000)),
                after(number % 1000)
            )
        }
        1_000_000..2_000_000 => format!("un millón{}", after(number % 1_000_000)),
        _ => format!(
            "{} millones{}",
            shorten_spanish(&spanish(number / 1_000_000)),
            after(number % 1_000_000)
        ),
    }
}

const GERMAN: [&str; 20] = [
    "null",
    "eins",
    "zwei",
    "drei",
    "vier",
    "fünf",
    "sechs",
    "sieben",
    "acht",
    "neun",
    "zehn",
    "elf",
    "zwölf",
    "dreizehn",
    "vierzehn",
    "fünfzehn",
    "sechzehn",
    "siebzehn",
    "achtzehn",
    "neunzehn",
];
const GERMAN_TENS: [&str; 10] = [
    "", "", "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig", "achtzig", "neunzig",
];

/// "Eins" is only for the end of a number.
pub fn shorten_german(number: &str) -> String {
    match number.strip_suffix("eins") {
        Some(start) => format!("{start}ein"),
        None => number.to_owned(),
    }
}

fn german(number: u64) -> String {
    let after = |rest: u64| {
        if rest == 0 {
            String::new()
        } else {
            german(rest)
        }
    };
    match number {
        0..20 => GERMAN[number as usize].to_owned(),
        20..100 if number.is_multiple_of(10) => GERMAN_TENS[number as usize / 10].to_owned(),
        20..100 => format!(
            "{}und{}",
            shorten_german(&german(number % 10)),
            GERMAN_TENS[number as usize / 10]
        ),
        100..1000 => {
            format!(
                "{}hundert{}",
                shorten_german(&german(number / 100)),
                after(number % 100)
            )
        }
        1000..1_000_000 => {
            format!(
                "{}tausend{}",
                shorten_german(&german(number / 1000)),
                after(number % 1000)
            )
        }
        _ => {
            let millions = match number / 1_000_000 {
                1 => "eine Million".to_owned(),
                millions => format!("{} Millionen", german(millions)),
            };
            format!("{millions} {}", after(number % 1_000_000))
                .trim_end()
                .to_owned()
        }
    }
}

const FRENCH: [&str; 20] = [
    "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze",
    "douze", "treize", "quatorze", "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf",
];
const FRENCH_TENS: [&str; 7] = [
    "",
    "",
    "vingt",
    "trente",
    "quarante",
    "cinquante",
    "soixante",
];

fn french(number: u64) -> String {
    let after = |rest: u64| {
        if rest == 0 {
            String::new()
        } else {
            format!(" {}", french(rest))
        }
    };
    match number {
        0..20 => FRENCH[number as usize].to_owned(),
        20..70 => {
            let tens = FRENCH_TENS[number as usize / 10];
            match number % 10 {
                0 => tens.to_owned(),
                1 => format!("{tens} et un"),
                ones => format!("{tens}-{}", french(ones)),
            }
        }
        71 => "soixante et onze".to_owned(),
        70..80 => format!("soixante-{}", french(number - 60)),
        80 => "quatre-vingts".to_owned(),
        81..100 => format!("quatre-vingt-{}", french(number - 80)),
        100..200 => format!("cent{}", after(number % 100)),
        200..1000 if number.is_multiple_of(100) => format!("{} cents", french(number / 100)),
        200..1000 => format!("{} cent{}", french(number / 100), after(number % 100)),
        1000..2000 => format!("mille{}", after(number % 1000)),
        2000..1_000_000 => {
            // They lose the plural before "mille"
            let thousands = french(number / 1000);
            let is_round = thousands.ends_with("vingts") || thousands.ends_with("cents");
            let thousands = if is_round {
                &thousands[..thousands.len() - 1]
            } else {
                &thousands
            };
            format!("{thousands} mille{}", after(number % 1000))
        }
        1_000_000..2_000_000 => format!("un million{}", after(number % 1_000_000)),
        _ => format!(
            "{} millions{}",
            french(number / 1_000_000),
            after(number % 1_000_000)
        ),
    }
}

const ENGLISH: [&str; 20] = [
    "zero",
    "one",
    "two",
    "three",
    "four",
    "five",
    "six",
    "seven",
    "eight",
    "nine",
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen",
];
const ENGLISH_TENS: [&str; 10] = [
    "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
];

fn english(number: u64) -> String {
    let after = |rest: u64| {
        if rest == 0 {
            String::new()
        } else {
            format!(" {}", english(rest))
        }
    };
    match number {
        0..20 => ENGLISH[number as usize].to_owned(),
        20..100 if number.is_multiple_of(10) => ENGLISH_TENS[number as usize / 10].to_owned(),
        20..100 => format!(
            "{}-{}",
            ENGLISH_TENS[number as usize / 10],
            english(number % 10)
        ),
        100..1000 if number.is_multiple_of(100) => format!("{} hundred", english(number / 100)),
        100..1000 => format!(
            "{} hundred and{}",
            english(number / 100),
            after(number % 100)
        ),
        1000..1_000_000 => format!(
            "{} thousand{}",
            english(number / 1000),
            after(number % 1000)
        ),
        _ => format!(
            "{} million{}",
            english(number / 1_000_000),
            after(number % 1_000_000)
        ),
    }
}

/// The value of a Roman numeral, only if it's written as it should.
pub fn roman(text: &str) -> Option<u64> {
    const PARTS: [(u64, &str); 13] = [
        (1000, "M"),
        (900, "CM"),
        (500, "D"),
        (400, "CD"),
        (100, "C"),
        (90, "XC"),
        (50, "L"),
        (40, "XL"),
        (10, "X"),
        (9, "IX"),
        (5, "V"),
        (4, "IV"),
        (1, "I"),
    ];
    let mut rest = text;
    let mut value = 0;
    for (part, letters) in PARTS {
        let mut count = 0;
        while let Some(after) = rest.strip_prefix(letters) {
            (rest, value, count) = (after, value + part, count + 1);
        }
        if count > 3 {
            return None;
        }
    }
    (rest.is_empty() && value > 0).then_some(value)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn check(words: Words, expected: &[(u64, &str)]) {
        for (number, text) in expected {
            assert_eq!(words.number(*number), *text);
        }
    }

    #[test]
    fn writes_numbers_in_words() {
        check(
            Words::Spanish,
            &[
                (0, "cero"),
                (16, "dieciséis"),
                (31, "treinta y uno"),
                (100, "cien"),
                (101, "ciento uno"),
                (555, "quinientos cincuenta y cinco"),
                (1998, "mil novecientos noventa y ocho"),
                (21_000, "veintiún mil"),
                (1_000_001, "un millón uno"),
                (31_000_000, "treinta y un millones"),
            ],
        );
        check(
            Words::German,
            &[
                (1, "eins"),
                (21, "einundzwanzig"),
                (101, "einhunderteins"),
                (143, "einhundertdreiundvierzig"),
                (2026, "zweitausendsechsundzwanzig"),
                (1_000_000, "eine Million"),
                (2_000_001, "zwei Millionen eins"),
            ],
        );
        check(
            Words::French,
            &[
                (21, "vingt et un"),
                (71, "soixante et onze"),
                (75, "soixante-quinze"),
                (80, "quatre-vingts"),
                (81, "quatre-vingt-un"),
                (99, "quatre-vingt-dix-neuf"),
                (200, "deux cents"),
                (243, "deux cent quarante-trois"),
                (80_000, "quatre-vingt mille"),
                (1998, "mille neuf cent quatre-vingt-dix-huit"),
            ],
        );
        check(
            Words::English,
            &[
                (42, "forty-two"),
                (143, "one hundred and forty-three"),
                (12_000, "twelve thousand"),
                (1_000_500, "one million five hundred"),
            ],
        );
        assert_eq!(Words::English.year(1998), "nineteen ninety-eight");
        assert_eq!(Words::English.year(1905), "nineteen oh five");
        assert_eq!(Words::English.year(2005), "two thousand five");
        assert_eq!(Words::German.year(1800), "achtzehnhundert");
        assert_eq!(Words::French.whole("007"), "zéro zéro sept");
    }

    #[test]
    fn reads_roman_numerals() {
        assert_eq!(roman("XIV"), Some(14));
        assert_eq!(roman("MCMXCVIII"), Some(1998));
        assert_eq!(roman("IIII"), None);
        assert_eq!(roman("IVX"), None);
        assert_eq!(roman(""), None);
    }
}
