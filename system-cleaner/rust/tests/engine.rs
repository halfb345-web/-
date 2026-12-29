use cleaner::{safe_delete, scanner::Control};
use std::fs;
use std::path::PathBuf;

fn sandbox(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("cleaner-{name}-{}", std::process::id()));
    let _ = fs::remove_dir_all(&dir);
    fs::create_dir_all(&dir).unwrap();
    dir.canonicalize().unwrap()
}

fn put(root: &PathBuf, rel: &str, data: &[u8]) -> PathBuf {
    let p = root.join(rel);
    fs::create_dir_all(p.parent().unwrap()).unwrap();
    fs::write(&p, data).unwrap();
    p
}

#[test]
fn refuses_dangerous_paths() {
    let root = sandbox("safe");
    let outside = put(&sandbox("outside"), "x.tmp", b"x");
    let private = put(&root, "Android/data/a.b/files/x.tmp", b"x");
    let media = put(&root, "Android/media/a.b/x.tmp", b"x");
    fs::create_dir_all(root.join("DCIM")).unwrap();
    std::os::unix::fs::symlink(&outside, root.join("link.tmp")).unwrap();
    for bad in [outside.clone(), private, root.clone(), root.join("DCIM"), root.join("link.tmp"),
                root.join("Android"), root.join("a/../../x")] {
        assert!(safe_delete::check(&root, &bad).is_err(), "{bad:?}");
    }
    assert!(safe_delete::check(&root, &media).is_ok());
    assert!(outside.exists());
}

#[test]
fn scans_classifies_and_cleans() {
    let root = sandbox("scan");
    let big = vec![7u8; 100 * 1024];
    put(&root, "DCIM/a.jpg", &big);
    put(&root, "Download/a-copy.jpg", &big);
    put(&root, "Download/app.apk", b"apk");
    put(&root, "Android/data/p/cache/secret.tmp", b"no");
    fs::create_dir_all(root.join("x/tmp")).unwrap();

    let report = serde_json::to_value(cleaner::scan(&root, &Control::default())).unwrap();
    let items = report["items"].as_array().unwrap();
    let of = |k: &str| items.iter().filter(|i| i["kind"] == k).collect::<Vec<_>>();
    assert_eq!(report["files"], 3);
    assert_eq!(of("duplicate").len(), 1);
    assert_eq!(of("duplicate")[0]["safe"], false);
    assert_eq!(of("apk").len(), 1);
    assert_eq!(of("empty")[0]["safe"], true);

    let targets: Vec<cleaner::Target> = serde_json::from_value(serde_json::json!([of("apk")[0], of("empty")[0]])).unwrap();
    let out = serde_json::to_value(cleaner::clean(&root, &targets)).unwrap();
    assert_eq!(out["removed"], 2);
    assert!(!root.join("Download/app.apk").exists() && !root.join("x/tmp").exists());
}

#[test]
fn keeps_files_changed_since_scan_and_full_folders() {
    let root = sandbox("changed");
    let f = put(&root, "d/a.tmp", b"abc");
    assert!(safe_delete::delete(&root, &f, 1, 0).is_err());
    assert!(safe_delete::delete(&root, &root.join("d"), 0, 0).is_err());
    assert!(f.exists());
}
