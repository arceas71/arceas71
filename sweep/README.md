# Sweep

Android phone cleaner. Everything runs on the phone; the app has no internet permission.

- **Duplicate files**: byte-identical copies (size, then SHA-256). Keeps the oldest. Hidden files and folders are skipped.
- **Junk and large files**: installers, temp/log files, unfinished downloads, files over 100 MB.
- **Security check**: flags apps with risky access or installed outside a store. Not a virus database.
- **Battery and speed**: battery health and temperature, memory, storage, apps unused for 30 days, settings shortcuts.

Android does not let apps clear other apps' caches or force-close them, so there is no "boost" button.

Install: download `sweep.apk` from Releases (Android 8 or newer) and allow installs from your browser.
Updating a debug-signed build needs the old one uninstalled first.

Tests: `javac -d /tmp/t app/src/main/java/com/arceas/sweep/Core.java tests/CoreTest.java && java -cp /tmp/t CoreTest`
