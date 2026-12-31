use evolva::brain::{plan, Status};
use evolva::language::{github_repo, intents, Intent::*};

#[test]
fn spec_examples() {
    assert_eq!(intents("روح لغيتهوب وابحثلي على مكتبة تضغط الصور."), [Search]);
    assert_eq!(intents("حلل هذا المشروع وتعلم طريقة خدمتو."), [Analyze, Learn]);
    assert_eq!(intents("احفظ المهارة باش نستعملها من بعد."), [Save]);
    assert_eq!(intents("جرب الكود وشوف إذا يخدم."), [Test]);
    assert_eq!(intents("إذا لقيت خطأ صلحو وعاود اختبر."), [Fix, Test]);
}

#[test]
fn french_and_english() {
    assert_eq!(intents("Cherche une librairie PDF et apprends-la"), [Search, Learn]);
    assert_eq!(intents("compare these two, then save"), [Compare, Save]);
}

#[test]
fn only_real_repo_links() {
    assert_eq!(github_repo("حلل https://github.com/tokio-rs/tokio.git"), Some("tokio-rs/tokio".into()));
    assert_eq!(github_repo("https://evil.com/github.com/a/b"), None);
    assert_eq!(github_repo("https://github.com/onlyowner"), None);
    assert_eq!(github_repo("https://github.com/a/.."), None);
}

#[test]
fn never_claims_unbuilt_work() {
    let p = plan("ابحث وتعلم واحفظ");
    assert!(p.steps.iter().skip(2).all(|s| s.status == Status::NotBuilt));
    assert!(plan("احذف المهارة").needs_confirmation);
    assert!(plan("xyz").intents.is_empty());
}
