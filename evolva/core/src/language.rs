//! Rule-based command understanding: Darija, Arabic, French, English.
//! No model here: Phase 2 replaces the guesswork, the types stay.
use serde::Serialize;

#[derive(Serialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum Intent {
    Search,
    Analyze,
    Compare,
    Learn,
    Save,
    Test,
    Fix,
    Improve,
    ListSkills,
    DeleteSkill,
}

const WORDS: &[(Intent, &[&str])] = &[
    (Intent::Search, &["ابحث", "ابحثلي", "حوس", "حوسلي", "قلب", "search", "find", "cherche", "chercher"]),
    (Intent::Analyze, &["حلل", "حللي", "analyze", "analyse", "analyser"]),
    (Intent::Compare, &["قارن", "قارنلي", "compare", "comparer"]),
    (Intent::Learn, &["تعلم", "تعلمها", "استخرج", "learn", "apprends", "apprendre", "extract"]),
    (Intent::Save, &["احفظ", "احفظها", "سجل", "save", "sauvegarde", "enregistre"]),
    (Intent::Test, &["اختبر", "جرب", "جربو", "test", "teste", "tester"]),
    (Intent::Fix, &["صلح", "صلحو", "صحح", "fix", "corrige", "corriger"]),
    (Intent::Improve, &["حسن", "حسنها", "حدث", "improve", "update", "ameliore"]),
    (Intent::ListSkills, &["اعرض", "وريني", "list", "show", "affiche"]),
    (Intent::DeleteSkill, &["احذف", "امسح", "فسخ", "delete", "remove", "supprime"]),
];

/// Lowercase, drop Arabic diacritics/tatweel, unify letter variants and French accents.
pub fn normalize(text: &str) -> String {
    text.to_lowercase()
        .chars()
        .filter(|c| !matches!(c, '\u{064B}'..='\u{065F}' | '\u{0640}' | '\u{0670}'))
        .map(|c| match c {
            'أ' | 'إ' | 'آ' => 'ا',
            'ى' => 'ي',
            'ة' => 'ه',
            'é' | 'è' | 'ê' => 'e',
            'à' | 'â' => 'a',
            other => other,
        })
        .collect()
}

/// Intents in the order the user said them, without repeats.
pub fn intents(text: &str) -> Vec<Intent> {
    let norm = normalize(text);
    let mut found = Vec::new();
    for token in norm.split(|c: char| !c.is_alphanumeric()) {
        // "وابحثلي" / "فتعلم": the conjunction is glued to the verb
        let bare = token.strip_prefix(['و', 'ف']).unwrap_or(token);
        let hit = WORDS
            .iter()
            .find(|(_, words)| words.iter().any(|w| *w == token || *w == bare));
        if let Some((intent, _)) = hit {
            if !found.contains(intent) {
                found.push(*intent);
            }
        }
    }
    found
}

/// `owner/repo` of the first well-formed GitHub repository link.
pub fn github_repo(text: &str) -> Option<String> {
    let valid = |s: &str| {
        !s.is_empty()
            && s != "."
            && s != ".."
            && s.chars().all(|c| c.is_ascii_alphanumeric() || "-_.".contains(c))
    };
    text.split_whitespace().find_map(|word| {
        let rest = word
            .strip_prefix("https://github.com/")
            .or_else(|| word.strip_prefix("github.com/"))?;
        let mut parts = rest.split(['/', '?', '#']);
        let owner = parts.next()?;
        let name = parts.next()?.trim_end_matches([',', '.', '،']);
        let name = name.strip_suffix(".git").unwrap_or(name);
        (valid(owner) && valid(name)).then(|| format!("{owner}/{name}"))
    })
}
