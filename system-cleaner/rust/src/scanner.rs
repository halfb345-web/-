//! Parallel directory walk with progress, pause and cancel.
use rayon::prelude::*;
use std::fs::{self, Metadata};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering::Relaxed};
use std::sync::Mutex;
use std::time::{Duration, UNIX_EPOCH};

pub struct File {
    pub path: PathBuf,
    pub size: u64,
    pub modified: u64,
}

#[derive(Default)]
pub struct Control {
    pub files: AtomicU64,
    pub bytes: AtomicU64,
    pub errors: AtomicU64,
    pub cancel: AtomicBool,
    pub pause: AtomicBool,
    pub dir: Mutex<String>,
}

impl Control {
    pub fn reset(&self) {
        self.files.store(0, Relaxed);
        self.bytes.store(0, Relaxed);
        self.errors.store(0, Relaxed);
        self.cancel.store(false, Relaxed);
        self.pause.store(false, Relaxed);
    }

    /// Blocks while paused; false once cancelled.
    pub fn alive(&self) -> bool {
        while self.pause.load(Relaxed) && !self.cancel.load(Relaxed) {
            std::thread::sleep(Duration::from_millis(100));
        }
        !self.cancel.load(Relaxed)
    }
}

#[derive(Default)]
pub struct Tree {
    pub files: Vec<File>,
    pub empty_dirs: Vec<File>,
}

pub fn mtime(meta: &Metadata) -> u64 {
    meta.modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map_or(0, |d| d.as_secs())
}

pub fn walk(root: &Path, dir: &Path, ctl: &Control) -> Tree {
    let mut tree = Tree::default();
    if !ctl.alive() {
        return tree;
    }
    if let Ok(mut current) = ctl.dir.lock() {
        *current = dir.to_string_lossy().into_owned();
    }
    let Ok(entries) = fs::read_dir(dir) else {
        ctl.errors.fetch_add(1, Relaxed);
        return tree;
    };
    let mut subdirs = Vec::new();
    let mut count = 0;
    for entry in entries.flatten() {
        count += 1;
        let path = entry.path();
        // DirEntry::metadata does not follow symlinks, so links are never traversed.
        let Ok(meta) = entry.metadata() else { continue };
        if meta.is_dir() {
            let rel = path.strip_prefix(root).unwrap_or(&path);
            // "Android" itself is walked to reach Android/media; data and obb are skipped.
            if rel == Path::new("Android") || !crate::safe_delete::protected(rel) {
                subdirs.push(path);
            }
        } else if meta.is_file() {
            ctl.files.fetch_add(1, Relaxed);
            ctl.bytes.fetch_add(meta.len(), Relaxed);
            tree.files.push(File { path, size: meta.len(), modified: mtime(&meta) });
        }
    }
    if count == 0 && dir != root {
        if let Ok(meta) = fs::symlink_metadata(dir) {
            tree.empty_dirs.push(File { path: dir.to_path_buf(), size: 0, modified: mtime(&meta) });
        }
    }
    for child in subdirs.par_iter().map(|d| walk(root, d, ctl)).collect::<Vec<_>>() {
        tree.files.extend(child.files);
        tree.empty_dirs.extend(child.empty_dirs);
    }
    tree
}
