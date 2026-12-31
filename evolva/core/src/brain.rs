//! The single core: command in, execution plan out.
use crate::language::{self, Intent};
use serde::Serialize;

#[derive(Serialize, Debug, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum Status {
    /// Really executed.
    Done,
    /// Planned, but the engine for it is not built yet. Never shown as success.
    NotBuilt,
}

#[derive(Serialize, Debug)]
pub struct Step {
    pub label: String,
    pub status: Status,
}

#[derive(Serialize, Debug)]
pub struct Plan {
    pub intents: Vec<Intent>,
    pub repo: Option<String>,
    pub needs_confirmation: bool,
    pub steps: Vec<Step>,
}

/// Label and the spec phase that will execute it.
fn describe(intent: Intent) -> (&'static str, u8) {
    match intent {
        Intent::Search => ("البحث في GitHub", 4),
        Intent::Analyze => ("تحليل المستودع", 4),
        Intent::Compare => ("المقارنة", 4),
        Intent::Learn => ("استخراج المهارة", 5),
        Intent::Test => ("اختبار المهارة", 5),
        Intent::Save => ("حفظ المهارة", 3),
        Intent::ListSkills => ("عرض المهارات", 3),
        Intent::DeleteSkill => ("حذف المهارة", 3),
        Intent::Fix => ("تصحيح الأخطاء", 7),
        Intent::Improve => ("تحسين المهارة", 7),
    }
}

pub fn plan(input: &str) -> Plan {
    let intents = language::intents(input);
    let done = |label: &str| Step { label: label.into(), status: Status::Done };
    let mut steps = vec![done("استلام الأمر")];
    if intents.is_empty() {
        steps.push(done("ما فهمتش الطلب، عاود صيغو"));
    } else {
        steps.push(done("تحليل الطلب"));
    }
    steps.extend(intents.iter().map(|&intent| {
        let (label, phase) = describe(intent);
        Step { label: format!("{label} (Phase {phase})"), status: Status::NotBuilt }
    }));
    Plan {
        repo: language::github_repo(input),
        needs_confirmation: intents.contains(&Intent::DeleteSkill),
        intents,
        steps,
    }
}
