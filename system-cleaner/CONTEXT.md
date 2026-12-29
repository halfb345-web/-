# System Cleaner Pro

Standalone app manager (no Shizuku). Access = root (`su`) or ADB (wireless debugging on Android 11+, `adb tcpip 5555` on 8-10).

- **Removed**: uninstalled for the current user only; restorable while the APK is on the system partition.
- **Critical**: never removed/disabled (`Rules.critical` + default dialer/SMS/launcher/keyboard).
- **Sensitive**: system app that triggers an extra warning.

Build: GitHub Actions (`system-cleaner-apk`). Not yet tested on a real device.

## v2: System Deep Cleaner Pro
- **Safe**: pre-selectable by "select safe" (old .tmp, empty temp folder, APK already installed).
- **Review**: everything else; never auto-selected.
- Engine in `rust/` (`cargo test`); CI builds it with cargo-ndk. Spec: `docs/spec-deep-cleaner.md`.
