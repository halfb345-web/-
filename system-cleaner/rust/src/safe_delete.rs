//! Every deletion passes through here. One file or one empty folder at a time: no recursive delete.
use std::fs;
use std::path::{Component, Path, PathBuf};

/// Standard folders of shared storage: their content may be cleaned, the folder itself never.
const KEEP_DIRS: &[&str] = &[
    "Android", "DCIM", "Download", "Documents", "Pictures", "Movies", "Music", "Alarms",
    "Notifications", "Ringtones", "Podcasts", "Audiobooks", "Recordings",
];

/// Android/data and Android/obb belong to other apps; Android itself is structural.
pub fn protected(rel: &Path) -> bool {
    let mut parts = rel.components().filter_map(|c| c.as_os_str().to_str());
    match (parts.next(), parts.next()) {
        (Some(a), second) if a.eq_ignore_ascii_case("android") => {
            !matches!(second, Some(s) if s.eq_ignore_ascii_case("media"))
        }
        _ => false,
    }
}

/// Returns the real path if deleting `path` (inside `root`) is allowed.
pub fn check(root: &Path, path: &Path) -> Result<PathBuf, &'static str> {
    if !path.is_absolute() || path.components().any(|c| matches!(c, Component::ParentDir)) {
        return Err("bad path");
    }
    let meta = fs::symlink_metadata(path).map_err(|_| "not found")?;
    if meta.file_type().is_symlink() {
        return Err("symbolic link");
    }
    let root = root.canonicalize().map_err(|_| "bad root")?;
    let real = path.canonicalize().map_err(|_| "not found")?;
    let rel = real.strip_prefix(&root).map_err(|_| "outside storage")?;
    let count = rel.components().count();
    if count == 0 || protected(rel) {
        return Err("protected");
    }
    if count == 1 && meta.is_dir() && KEEP_DIRS.iter().any(|d| rel.as_os_str().eq_ignore_ascii_case(d)) {
        return Err("protected");
    }
    Ok(real)
}

/// `size` and `modified` are what the user confirmed: a file changed since the scan is kept.
pub fn delete(root: &Path, path: &Path, size: u64, modified: u64) -> Result<(), String> {
    let real = check(root, path)?;
    let meta = fs::symlink_metadata(&real).map_err(|e| e.to_string())?;
    if meta.is_dir() {
        // remove_dir fails on a non-empty folder, which is what we want.
        return fs::remove_dir(&real).map_err(|e| e.to_string());
    }
    if meta.len() != size || crate::scanner::mtime(&meta) != modified {
        return Err("changed since scan".into());
    }
    fs::remove_file(&real).map_err(|e| e.to_string())
}
