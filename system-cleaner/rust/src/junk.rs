//! Classification. Only disposable temporary files are "safe"; age or size alone never is.
use crate::scanner::File;
use std::path::Path;

#[derive(Clone, Copy, Debug, PartialEq, serde::Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Kind {
    Temp,
    Empty,
    Cache,
    Apk,
    Log,
    Archive,
    Large,
    Duplicate,
}

const DAY: u64 = 86_400;
const LARGE: u64 = 100 * 1024 * 1024;

pub fn extension(path: &Path) -> String {
    path.extension().and_then(|e| e.to_str()).unwrap_or("").to_ascii_lowercase()
}

fn inside(rel: &Path, names: &[&str]) -> bool {
    let Some(parent) = rel.parent() else { return false };
    parent
        .components()
        .filter_map(|c| c.as_os_str().to_str())
        .any(|c| names.iter().any(|n| c.eq_ignore_ascii_case(n)))
}

/// (kind, safe to pre-select)
pub fn classify(root: &Path, f: &File, now: u64) -> Option<(Kind, bool)> {
    let rel = f.path.strip_prefix(root).ok()?;
    let ext = extension(&f.path);
    let age = now.saturating_sub(f.modified) / DAY;
    // A file written today may still be in use.
    if matches!(ext.as_str(), "tmp" | "temp") {
        return Some((Kind::Temp, age >= 1));
    }
    if inside(rel, &[".thumbnails", ".cache", "cache"]) {
        return Some((Kind::Cache, false));
    }
    match ext.as_str() {
        "apk" | "apks" | "xapk" | "apkm" => Some((Kind::Apk, false)),
        "log" => Some((Kind::Log, false)),
        "zip" | "rar" | "7z" | "tar" | "gz" if inside(rel, &["download"]) && age >= 30 => {
            Some((Kind::Archive, false))
        }
        _ if f.size >= LARGE => Some((Kind::Large, false)),
        _ => None,
    }
}

/// An empty folder is safe only when its name says it is temporary.
pub fn empty_dir_safe(path: &Path) -> bool {
    let name = path.file_name().and_then(|n| n.to_str()).unwrap_or("").to_ascii_lowercase();
    matches!(name.as_str(), "tmp" | "temp" | ".tmp" | ".temp" | "cache" | ".cache")
}

/// Storage distribution bucket.
pub fn bucket(path: &Path) -> &'static str {
    match extension(path).as_str() {
        "jpg" | "jpeg" | "png" | "gif" | "webp" | "heic" | "bmp" => "images",
        "mp4" | "mkv" | "avi" | "mov" | "3gp" | "webm" => "videos",
        "mp3" | "m4a" | "aac" | "ogg" | "opus" | "wav" | "flac" | "amr" => "audio",
        "pdf" | "doc" | "docx" | "xls" | "xlsx" | "ppt" | "pptx" | "txt" | "epub" => "documents",
        "zip" | "rar" | "7z" | "tar" | "gz" => "archives",
        "apk" | "apks" | "xapk" | "apkm" => "apk",
        _ => "other",
    }
}
