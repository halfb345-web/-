//! Same size first, then SHA-256 of the whole content. Names are never compared.
use crate::scanner::{Control, File};
use rayon::prelude::*;
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::io::Read;

/// Smaller files free almost nothing and cost a lot of reads.
const MIN: u64 = 64 * 1024;

fn hash(f: &File, ctl: &Control) -> Option<[u8; 32]> {
    let mut file = std::fs::File::open(&f.path).ok()?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; 64 * 1024];
    loop {
        if !ctl.alive() {
            return None;
        }
        match file.read(&mut buf).ok()? {
            0 => return Some(hasher.finalize().into()),
            n => hasher.update(&buf[..n]),
        }
    }
}

/// Indexes of the redundant copies, each with the index of the copy that is kept (the oldest).
pub fn find(files: &[File], ctl: &Control) -> Vec<(usize, usize)> {
    let mut by_size: HashMap<u64, Vec<usize>> = HashMap::new();
    for (i, f) in files.iter().enumerate() {
        if f.size >= MIN {
            by_size.entry(f.size).or_default().push(i);
        }
    }
    let candidates: Vec<usize> = by_size.into_values().filter(|g| g.len() > 1).flatten().collect();
    let hashed: Vec<(usize, [u8; 32])> = candidates
        .into_par_iter()
        .filter_map(|i| hash(&files[i], ctl).map(|h| (i, h)))
        .collect();
    let mut groups: HashMap<[u8; 32], Vec<usize>> = HashMap::new();
    for (i, h) in hashed {
        groups.entry(h).or_default().push(i);
    }
    let mut out = Vec::new();
    for mut group in groups.into_values().filter(|g| g.len() > 1) {
        group.sort_by(|&a, &b| (files[a].modified, &files[a].path).cmp(&(files[b].modified, &files[b].path)));
        out.extend(group[1..].iter().map(|&i| (i, group[0])));
    }
    out
}
