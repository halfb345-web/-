//! Scan and clean shared storage. Kotlin talks to this through JNI with JSON strings.
pub mod duplicates;
pub mod junk;
pub mod safe_delete;
pub mod scanner;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jstring};
use jni::JNIEnv;
use junk::Kind;
use scanner::Control;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, HashMap, HashSet};
use std::path::Path;
use std::sync::atomic::Ordering::Relaxed;
use std::sync::{LazyLock, Mutex};
use std::time::{SystemTime, UNIX_EPOCH};

/// Per category, largest first, so a huge phone does not exhaust memory in the UI.
const PER_KIND: usize = 500;

#[derive(Serialize)]
pub struct Item {
    path: String,
    size: u64,
    modified: u64,
    kind: Kind,
    safe: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    copy_of: Option<String>,
}

#[derive(Serialize)]
pub struct Folder {
    name: String,
    size: u64,
}

#[derive(Serialize)]
pub struct Report {
    items: Vec<Item>,
    types: BTreeMap<&'static str, u64>,
    folders: Vec<Folder>,
    files: u64,
    bytes: u64,
    errors: u64,
    cancelled: bool,
}

pub fn scan(root: &Path, ctl: &Control) -> Report {
    ctl.reset();
    let now = SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_secs());
    let tree = scanner::walk(root, root, ctl);

    let mut types = BTreeMap::new();
    let mut folders: HashMap<String, u64> = HashMap::new();
    let mut items = Vec::new();
    let item = |f: &scanner::File, kind, safe, copy_of: Option<String>| Item {
        path: f.path.to_string_lossy().into_owned(),
        size: f.size,
        modified: f.modified,
        kind,
        safe,
        copy_of,
    };
    let mut classified = HashSet::new();
    for (i, f) in tree.files.iter().enumerate() {
        *types.entry(junk::bucket(&f.path)).or_insert(0) += f.size;
        if let Some(rel) = f.path.strip_prefix(root).ok().filter(|r| r.components().count() > 1) {
            if let Some(top) = rel.components().next() {
                *folders.entry(top.as_os_str().to_string_lossy().into_owned()).or_insert(0) += f.size;
            }
        }
        if let Some((kind, safe)) = junk::classify(root, f, now) {
            classified.insert(i);
            items.push(item(f, kind, safe, None));
        }
    }
    // A file is listed once: a redundant copy already in another category stays there.
    for (copy, original) in duplicates::find(&tree.files, ctl) {
        if !classified.contains(&copy) {
            let keep = tree.files[original].path.to_string_lossy().into_owned();
            items.push(item(&tree.files[copy], Kind::Duplicate, false, Some(keep)));
        }
    }
    for d in &tree.empty_dirs {
        items.push(item(d, Kind::Empty, junk::empty_dir_safe(&d.path), None));
    }

    items.sort_by(|a, b| b.safe.cmp(&a.safe).then(b.size.cmp(&a.size)));
    let mut seen: HashMap<u8, usize> = HashMap::new();
    items.retain(|i| {
        let n = seen.entry(i.kind as u8).or_insert(0);
        *n += 1;
        *n <= PER_KIND
    });

    let mut folders: Vec<Folder> = folders.into_iter().map(|(name, size)| Folder { name, size }).collect();
    folders.sort_by(|a, b| b.size.cmp(&a.size));
    folders.truncate(10);

    Report {
        items,
        types,
        folders,
        files: ctl.files.load(Relaxed),
        bytes: ctl.bytes.load(Relaxed),
        errors: ctl.errors.load(Relaxed),
        cancelled: ctl.cancel.load(Relaxed),
    }
}

#[derive(Deserialize)]
pub struct Target {
    path: String,
    size: u64,
    modified: u64,
}

#[derive(Serialize)]
pub struct Outcome {
    removed: u64,
    freed: u64,
    failed: Vec<String>,
}

pub fn clean(root: &Path, targets: &[Target]) -> Outcome {
    let mut out = Outcome { removed: 0, freed: 0, failed: Vec::new() };
    for t in targets {
        match safe_delete::delete(root, Path::new(&t.path), t.size, t.modified) {
            Ok(()) => {
                out.removed += 1;
                out.freed += t.size;
            }
            Err(e) => out.failed.push(format!("{}: {e}", t.path)),
        }
    }
    out
}

static CONTROL: LazyLock<Control> = LazyLock::new(Control::default);
static RUNNING: Mutex<()> = Mutex::new(());

fn read(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(Into::into).unwrap_or_default()
}

fn write(env: &mut JNIEnv, s: String) -> jstring {
    env.new_string(s).map(|j| j.into_raw()).unwrap_or(std::ptr::null_mut())
}

// A panic must not unwind into the JVM.
fn guarded<T: Serialize>(f: impl FnOnce() -> T + std::panic::UnwindSafe) -> String {
    std::panic::catch_unwind(f)
        .ok()
        .and_then(|v| serde_json::to_string(&v).ok())
        .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_dz_bil_syscleaner_Native_scan(mut env: JNIEnv, _: JClass, root: JString) -> jstring {
    let root = read(&mut env, &root);
    let json = guarded(move || {
        let _one = RUNNING.lock().unwrap_or_else(|e| e.into_inner());
        // Four threads: enough for flash storage without draining the battery.
        match rayon::ThreadPoolBuilder::new().num_threads(4).build() {
            Ok(pool) => pool.install(|| scan(Path::new(&root), &CONTROL)),
            Err(_) => scan(Path::new(&root), &CONTROL),
        }
    });
    write(&mut env, json)
}

#[no_mangle]
pub extern "system" fn Java_dz_bil_syscleaner_Native_clean(
    mut env: JNIEnv,
    _: JClass,
    root: JString,
    targets: JString,
) -> jstring {
    let root = read(&mut env, &root);
    let targets = read(&mut env, &targets);
    let json = guarded(move || {
        let targets: Vec<Target> = serde_json::from_str(&targets).unwrap_or_default();
        clean(Path::new(&root), &targets)
    });
    write(&mut env, json)
}

#[no_mangle]
pub extern "system" fn Java_dz_bil_syscleaner_Native_progress(mut env: JNIEnv, _: JClass) -> jstring {
    let dir = CONTROL.dir.lock().map(|d| d.clone()).unwrap_or_default();
    let json = serde_json::json!({
        "files": CONTROL.files.load(Relaxed),
        "bytes": CONTROL.bytes.load(Relaxed),
        "dir": dir,
    });
    write(&mut env, json.to_string())
}

#[no_mangle]
pub extern "system" fn Java_dz_bil_syscleaner_Native_pause(_: JNIEnv, _: JClass, on: jboolean) {
    CONTROL.pause.store(on != 0, Relaxed);
}

#[no_mangle]
pub extern "system" fn Java_dz_bil_syscleaner_Native_cancel(_: JNIEnv, _: JClass) {
    CONTROL.cancel.store(true, Relaxed);
}
