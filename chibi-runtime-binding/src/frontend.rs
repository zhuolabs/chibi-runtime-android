// devoice-v2, adapted from chibi-runtime's js/frontend.js (Apache-2.0).
#[derive(Default)]
struct Mora {
    onset: Vec<usize>,
    end: usize,
    final_mark: bool,
}

fn voiceless(phone: &str) -> bool {
    matches!(
        phone,
        "k" | "ky"
            | "kw"
            | "s"
            | "sh"
            | "t"
            | "ty"
            | "ch"
            | "ts"
            | "h"
            | "hy"
            | "f"
            | "fy"
            | "p"
            | "py"
    )
}

pub fn devoice(symbols: &mut [String], pitch: &[u8]) {
    let mut morae: Vec<Mora> = Vec::new();
    let mut onset = Vec::new();
    for (index, phone) in symbols.iter().enumerate() {
        match phone.as_str() {
            "<sp>" | "<eos>" | "_" | "?" | "!" => {
                if let Some(last) = morae.last_mut() {
                    last.final_mark |= phone != "<sp>";
                }
            }
            "a" | "i" | "u" | "e" | "o" | "A" | "I" | "U" | "E" | "O" | "N" | "cl" => {
                morae.push(Mora {
                    onset: std::mem::take(&mut onset),
                    end: index,
                    ..Mora::default()
                });
            }
            "<bos>" | "<pad>" | "<unk>" => (),
            _ => onset.push(index),
        }
    }

    let last_onset = |m: &Mora| m.onset.last().map(|&index| symbols[index].as_str());
    let first_onset = |m: &Mora| m.onset.first().map(|&index| symbols[index].as_str());
    let candidate = |m: &Mora| {
        matches!(symbols[m.end].as_str(), "i" | "u") && last_onset(m).is_some_and(voiceless)
    };
    let can_devoice = |index: usize| {
        let m = &morae[index];
        if m.final_mark || index + 1 == morae.len() {
            return last_onset(m) == Some("s") && symbols[m.end] == "u";
        }
        let next = &morae[index + 1];
        pitch[m.end] != 3 && symbols[next.end] != "cl" && first_onset(next).is_some_and(voiceless)
    };

    let mut devoiced = vec![false; morae.len()];
    let mut index = 0;
    while index < morae.len() {
        let current = &morae[index];
        if !candidate(current) || (index > 0 && devoiced[index - 1]) || !can_devoice(index) {
            index += 1;
            continue;
        }
        if !current.final_mark
            && morae.get(index + 1).is_some_and(|next| {
                matches!(
                    first_onset(next),
                    Some("s" | "sh" | "h" | "hy" | "f" | "fy")
                ) && candidate(next)
                    && can_devoice(index + 1)
            })
        {
            devoiced[index + 1] = true;
            index += 2;
        } else {
            devoiced[index] = true;
            index += 1;
        }
    }
    for (mora, devoiced) in morae.into_iter().zip(devoiced) {
        if devoiced {
            symbols[mora.end].make_ascii_uppercase();
        }
    }
}
