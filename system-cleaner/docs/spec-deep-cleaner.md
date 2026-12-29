# System Deep Cleaner Pro — spec (v2)

Package `com.deepcleaner.systempro`, built on System Cleaner Pro.

## Done in v2
- [x] Rust engine: parallel scan, progress, pause/cancel, SHA-256 duplicates, classification, safe delete (JNI, JSON)
- [x] Cleaner screen: scan, categories, select safe, confirm, delete, report, history; ar/en
- [x] Clear all app caches (ADB/root), storage by type, largest folders, dashboard totals

## Not yet
- [ ] Shizuku mode (the built-in wireless ADB gives the same shell rights)
- [ ] Leftover folders of removed apps; root-only folders (/data/local/tmp, /data/cache)
- [ ] Per-app cache/data sizes, unused apps (usage access)
- [ ] Room database (history is a JSON-lines file)
- [ ] Release signing (CI builds a debug APK)
- [ ] Test on a real device

## Safety rules
One file or empty folder per delete; no links, no `..`, nothing outside shared storage,
nothing in Android/data or Android/obb; a file changed since the scan is kept.
