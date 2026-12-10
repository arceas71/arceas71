# Sweep

Android phone cleaner. Everything runs on the phone; the app has no internet permission and uploads nothing.

- **Duplicate files**: byte-identical copies (size, first 64 KB, then full SHA-256). The oldest copy is marked KEEP.
  Includes WhatsApp and Telegram media. Only photos, videos, audio, documents, archives and installers are
  pre-ticked, nothing inside another app's folder is ticked for you, and a warning shows if every copy in a set is ticked.
- **Similar photos**: resized, re-sent and burst shots (256-bit difference hash). Shows thumbnails, marks the
  highest resolution BEST, ticks nothing for you.
- **Junk and large files**: installers, temp/log files, unfinished downloads, files over 100 MB, grouped by kind.
- **Security check**: screen lock, USB debugging, security update age; APK files (ones received in WhatsApp are marked
  CHECK NOW); apps with risky access or installed outside a store. "Check on VirusTotal" opens the VirusTotal report
  for the file's SHA-256 in your browser. Not a virus database: run Play Protect too.
- **Apps and cache**: app sizes, biggest caches, apps not opened in 30 days, and Android's own "clear all apps' cache"
  request (Android 11+, you confirm it).
- **Battery and speed**: battery health, temperature, charge cycles (Android 14+), memory, storage, and the settings
  that drain the battery.

Never scanned: hidden files and folders, other apps' `Android/data` and `Android/obb`, chat databases and backups.
Android does not let an app force-close other apps or silently clear their data, so there is no "boost" button.

Install: download `sweep.apk` from Releases (Android 8 or newer) and allow installs from your browser.
Every build is debug-signed with a fresh key, so uninstall the old version before installing a new one.

Tests (both run on every push by `.github/workflows/sweep.yml`):
- Logic, runs anywhere: `javac -d /tmp/t app/src/main/java/com/arceas/sweep/Core.java tests/CoreTest.java && java -cp /tmp/t CoreTest`
- Emulator, Android 14: `tests/smoke.py` taps through every screen and checks which real files are deleted and which survive.
  `testapp/` is an empty app with risky permissions used only by that test.

A release is published only after both pass, and only for a commit whose message contains `[release]` (or a manual run).
