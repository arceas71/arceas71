# Sweep

Android phone cleaner. Everything runs on the phone. The one thing that uses the internet is **Virus scan**, which
sends file fingerprints (SHA-256, never the files) to VirusTotal with your own free key. Nothing else is uploaded.

- **Virus scan**: checks your apps and APK files against about 70 antivirus engines on VirusTotal. Needs a free
  VirusTotal key, which you paste in once. APK files received in WhatsApp are checked first, then apps installed outside
  a store, then flagged apps; "Scan all apps too" adds the rest. A free key allows 4 checks a minute and 500 a day, so
  the scan is paced to stay under that, keeps the screen on, and remembers answers (7 days; files VirusTotal has never
  seen, 1 day). Results are sorted dangerous, suspicious, low risk, unknown; tap one to open its VirusTotal report,
  uninstall the app or delete the file. "Unknown" means VirusTotal has never seen the file, which is common and is
  not a sign of danger.
- **Duplicate files**: byte-identical copies (size, first 64 KB, then full SHA-256). The oldest copy is marked KEEP.
  Includes WhatsApp and Telegram media. Only photos, videos, audio, documents, archives and installers are
  pre-ticked, nothing inside another app's folder is ticked for you, and a warning shows if every copy in a set is ticked.
- **Similar photos**: resized, re-sent and burst shots (256-bit difference hash). Shows thumbnails, marks the
  highest resolution BEST, ticks nothing for you.
- **Junk and large files**: installers, temp/log files, unfinished downloads, files over 100 MB, grouped by kind.
- **Security check**: screen lock, USB debugging, security update age; APK files (ones received in WhatsApp are marked
  CHECK NOW); apps with risky access or installed outside a store. "Check on VirusTotal" opens the VirusTotal report
  for the file's SHA-256 in your browser. This is a list of warning signs, not a virus database: use Virus scan and
  Play Protect for that.
- **Apps and cache**: app sizes, biggest caches, apps not opened in 30 days, and Android's own "clear all apps' cache"
  request (Android 11+, you confirm it).
- **Battery and speed**: battery health, temperature, charge cycles (Android 14+), memory, storage, and the settings
  that drain the battery.

Never scanned: hidden files and folders, other apps' `Android/data` and `Android/obb`, chat databases and backups.
Android does not let an app force-close other apps or silently clear their data, so there is no "boost" button.
Virus scan checks an app's main APK, and it is only as good as VirusTotal's knowledge of that file.

Install: download `sweep.apk` from Releases (Android 8 or newer) and allow installs from your browser.
Every build is signed with a fresh key (a stable signing key cannot be stored by the build), so uninstall the old
version before installing a new one.

Tests (all run on every push by `.github/workflows/sweep.yml`):
- Logic, runs anywhere: `javac -d /tmp/t app/src/main/java/com/arceas/sweep/{Core,VirusTotal,VtScan}.java tests/CoreTest.java tests/VtTest.java && java -cp /tmp/t CoreTest && java -cp /tmp/t VtTest`.
  `VtTest` runs the real VirusTotal client against a fake server on this machine: every kind of answer, the pacing,
  quota and offline retries, bad key, saved answers and cancelling.
- Lint for code that crashes on some Android versions or misses a permission (`gradle :app:lintDebug`).
- Emulator, Android 14: `tests/smoke.py` taps through every screen and checks which real files are deleted and which survive.
  It runs twice. First the release APK, the one that is published, which makes one request to the real VirusTotal with a
  made-up key and must be turned down. Then the debug APK, which is the only build that accepts test settings, pointed
  at a fake VirusTotal that answers dangerous, suspicious, low risk, clean and unknown, to check what the scan shows.
  `testapp/` is an empty app with risky permissions used only by that test.

A release is published only after all of that passes, and only for a commit whose message contains `[release]` (or a manual run).
