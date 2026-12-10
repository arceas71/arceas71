"""Drives the installed app on an Android emulator and checks what really happens to files.

Run from the sweep/ folder after `gradle assembleDebug`. Screenshots go to shots/.
"""
import hashlib, os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = "com.arceas.sweep"
APK = "app/build/outputs/apk/debug/app-debug.apk"
BAIT = "testapp/build/outputs/apk/debug/testapp-debug.apk"
WA = "/sdcard/Android/media/com.whatsapp/WhatsApp"
CACHE = "/sdcard/Android/data/com.arceas.sweeptestapp/cache"


def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True).stdout


def sh(command):
    return adb("shell", command).decode("utf-8", "replace")


def exists(path):
    return subprocess.run(["adb", "shell", "ls '%s'" % path], capture_output=True).returncode == 0


def nodes():
    """(text, x, y, resource id) for everything with text on screen."""
    xml = ""
    for _ in range(10):
        try:
            adb("shell", "rm -f /data/local/tmp/ui.xml")
            adb("shell", "uiautomator", "dump", "/data/local/tmp/ui.xml")
            xml = adb("shell", "cat", "/data/local/tmp/ui.xml").decode("utf-8", "replace")
            root = ET.fromstring(xml)
            break
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(1)
    else:
        raise AssertionError("could not read the screen: " + xml[:3000])
    found = []
    for node in root.iter("node"):
        text = node.get("text", "")
        if text:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            found.append((text, (x1 + x2) // 2, (y1 + y2) // 2, node.get("resource-id", "")))
    return found


def screen_text():
    return "\n".join(n[0] for n in nodes())


def touch(x, y):
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(2)


def swipe(down_the_page=True):
    w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
    a, b = (0.75, 0.35) if down_the_page else (0.35, 0.75)
    adb("shell", "input", "swipe", str(w // 2), str(int(h * a)), str(w // 2), str(int(h * b)), "300")
    time.sleep(1)


def top():
    for _ in range(4):
        swipe(False)


def find(label, scroll=False, tries=20):
    for i in range(tries):
        for text, x, y, _ in nodes():
            if text.startswith(label):
                return x, y
        if not scroll:
            time.sleep(1.5)
        elif i % 7 == 6:
            top()
        else:
            swipe()
    raise AssertionError("not on screen: " + label)


def tap(label, scroll=False):
    touch(*find(label, scroll))


def press(button):
    """Taps a dialog button, whatever capitals the theme draws it in."""
    for _ in range(10):
        for text, x, y, ident in nodes():
            if text.lower() == button.lower() and ident.startswith("android:id/button"):
                return touch(x, y)
        time.sleep(1)
    raise AssertionError("no dialog button: " + button)


def whole_page():
    """All the text on the page, read from top to bottom."""
    top()
    seen, last = [], None
    for _ in range(15):
        now = [n[0] for n in nodes()]
        seen += [t for t in now if t not in seen]
        if now == last:
            break
        last = now
        swipe()
    top()
    return "\n".join(seen)


def back():
    adb("shell", "input", "keyevent", "4")
    time.sleep(2)


def shot(name):
    with open("shots/%s.png" % name, "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))


def step(name):
    print("== " + name, flush=True)


def prepare():
    step("install and make test files")
    adb("install", "-r", APK)
    adb("install", "-r", "-g", BAIT)
    adb("shell", "appops", "set", PKG, "GET_USAGE_STATS", "allow")
    sh("settings put system screen_off_timeout 2147483647")
    for d in ("/sdcard/DCIM/Camera", "/sdcard/Download", WA + "/Media/WhatsApp Images",
              WA + "/Media/WhatsApp Documents", WA + "/Databases"):
        sh("mkdir -p '%s'" % d)
    adb("push", "tests/fixtures/scene_a.jpg", "/sdcard/DCIM/Camera/scene_a.jpg")
    adb("push", "tests/fixtures/scene_a_small.jpg", "/sdcard/Download/scene_a_small.jpg")
    adb("push", "tests/fixtures/scene_b.jpg", "/sdcard/DCIM/Camera/scene_b.jpg")
    adb("push", "tests/fixtures/scene_c.jpg", "/sdcard/Download/receipt.jpg")
    time.sleep(2)  # the copies must be newer than the original
    sh("cp /sdcard/Download/receipt.jpg /sdcard/Download/receipt_copy.jpg")
    sh("cp /sdcard/Download/receipt.jpg '%s/Media/WhatsApp Images/IMG-WA0001.jpg'" % WA)
    adb("push", BAIT, WA + "/Media/WhatsApp Documents/Wedding Invitation.apk")
    sh("echo not-really-an-apk > /sdcard/Download/installer.apk")
    sh("echo x > /sdcard/Download/old.log")
    sh("echo game-data > /sdcard/Download/level1.dat && sleep 1 && cp /sdcard/Download/level1.dat /sdcard/Download/level2.dat")
    sh("dd if=/dev/zero of=/sdcard/Download/movie.mp4 bs=1048576 count=101")
    sh("dd if=/dev/zero of=%s/Databases/msgstore.db.crypt14 bs=1048576 count=101" % WA)
    sh("mkdir -p %s && echo cached > %s/blob" % (CACHE, CACHE))


def run():
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    find("Duplicate files")
    shot("1-home")

    step("first run: the permission button opens Android's settings page")
    tap("Duplicate files")
    tap("Allow file access")
    resumed = sh("dumpsys activity activities | grep ResumedActivity")
    assert PKG not in resumed and "settings" in resumed.lower(), resumed
    shot("1b-permission")
    adb("shell", "appops", "set", PKG, "MANAGE_EXTERNAL_STORAGE", "allow")
    back()
    time.sleep(3)
    if "Identical copies, including" in screen_text():  # Android restarted the app
        print("app restarted after the permission change")
        tap("Duplicate files")

    step("duplicates: only the plain copy is ticked")
    find("Delete 1 file (")
    shot("2-duplicates")
    page = whole_page()
    assert "Download/receipt_copy.jpg" in page and "IMG-WA0001.jpg" in page, page
    assert "msgstore" not in page and "movie.mp4" not in page, page
    assert "level2.dat" in page, "the unfamiliar duplicate should be listed but not ticked\n" + page
    tap("Delete 1 file (")
    find("Delete 1 file?")
    press("Delete")
    find("Delete ticked files")
    assert not exists("/sdcard/Download/receipt_copy.jpg"), "copy was not deleted"
    assert exists("/sdcard/Download/receipt.jpg"), "original was deleted"
    assert exists(WA + "/Media/WhatsApp Images/IMG-WA0001.jpg"), "WhatsApp copy was deleted"
    assert exists("/sdcard/Download/level2.dat"), "unfamiliar file type was deleted"
    sh("rm /sdcard/Download/level1.dat /sdcard/Download/level2.dat")
    back()
    tap("Duplicate files")
    find("Delete ticked files")

    step("duplicates: warns before the last copy goes")
    tap("Download/receipt.jpg")
    tap("Android/media/com.whatsapp")
    tap("Delete 2 files")
    message = screen_text()
    assert "Every copy in 1 set" in message and "disappear" in message, message
    shot("2b-warning")
    press("Cancel")
    assert exists("/sdcard/Download/receipt.jpg"), "cancel still deleted"
    back()

    step("similar photos")
    tap("Similar photos")
    find("Delete ticked files")
    time.sleep(3)  # thumbnails
    shot("3-similar")
    page = whole_page()
    assert "DCIM/Camera/scene_a.jpg" in page and "Download/scene_a_small.jpg" in page, page
    assert "scene_b" not in page, "an unrelated photo was matched\n" + page
    tap("Tick all extra copies")
    find("Delete 2 files (")
    tap("Tick all extra copies")
    find("Delete ticked files")
    back()

    step("security: risky app, chat APK, VirusTotal fingerprint")
    tap("Security check")
    find("APK files", scroll=True)
    page = whole_page()
    shot("4-security")
    for wanted in ("CHECK NOW · Wedding Invitation.apk", "In WhatsApp", "installer.apk",
                   "CHECK NOW · Risky Test App", "Can read or send SMS"):
        assert wanted in page, wanted + "\n" + page
    tap("CHECK NOW · Risky Test App", scroll=True)
    shot("4b-app-menu")
    tap("Check on VirusTotal")
    find("Your browser opens")
    with open(BAIT, "rb") as f:
        digest = hashlib.sha256(f.read()).hexdigest()
    message = screen_text()
    assert digest in message, "fingerprint does not match the installed APK\n" + message
    shot("4c-virustotal")
    press("Cancel")
    back()

    step("junk: large files are not ticked, databases never listed")
    tap("Junk and large files")
    find("Tick installers")
    page = whole_page()
    assert "Download/movie.mp4" in page and "Wedding Invitation.apk" in page, page
    assert "msgstore" not in page, "chat backup was listed\n" + page
    tap("Tick installers")
    find("Delete 3 files (")
    shot("5-junk")
    tap("Delete 3 files (")
    find("Delete 3 files?")
    press("Delete")
    find("Delete ticked files")
    for gone in ("/sdcard/Download/installer.apk", "/sdcard/Download/old.log",
                 WA + "/Media/WhatsApp Documents/Wedding Invitation.apk"):
        assert not exists(gone), gone + " still there"
    assert exists("/sdcard/Download/movie.mp4"), "large file was deleted"
    assert exists(WA + "/Databases/msgstore.db.crypt14"), "chat backup was deleted"
    back()

    step("apps and cache")
    tap("Apps and cache")
    find("Clear all apps")
    find("Risky Test App", scroll=True)
    top()
    shot("6-apps")
    assert exists(CACHE + "/blob"), "test cache file missing"
    tap("Clear all apps")
    time.sleep(3)
    shot("6b-clear-cache")
    print(screen_text())
    resumed = sh("dumpsys activity activities | grep ResumedActivity")
    assert PKG not in resumed, "Android's clear-cache question did not open\n" + resumed
    for _, x, y, ident in nodes():
        if ident == "android:id/button1":
            touch(x, y)
            break
    else:
        raise AssertionError("no confirm button\n" + screen_text())
    time.sleep(5)
    find("Clear all apps", scroll=True)
    assert not exists(CACHE + "/blob"), "cache was not cleared"
    back()

    step("battery and speed")
    tap("Battery and speed")
    page = whole_page()
    for wanted in ("Battery ", "Memory", "Storage", "Screen timeout: Never", "Auto-sync", "Location"):
        assert wanted in page, wanted + "\n" + page
    shot("7-battery")
    back()

    step("apps not opened in 30 days (clock moved 40 days ahead)")
    adb("root")
    adb("wait-for-device")
    time.sleep(3)
    sh("settings put global auto_time 0")
    later = int(sh("date +%s")) + 40 * 86400
    sh("date -u " + time.strftime("%m%d%H%M%Y.%S", time.gmtime(later)))
    assert int(sh("date +%s")) >= later - 120, "clock did not move"
    tap("Apps and cache")
    find("Not opened in 30 days")
    time.sleep(3)
    page = whole_page()
    shot("8-unused")
    assert page.index("Not opened in 30 days") < page.index("Risky Test App") < page.index("Most cache"), page

    log = adb("logcat", "-d").decode("utf-8", "replace")
    assert "ANR in " + PKG not in log, "app stopped responding"
    crash = adb("logcat", "-d", "-b", "crash").decode("utf-8", "replace")
    assert PKG not in crash, crash
    print("SMOKE PASSED")


os.makedirs("shots", exist_ok=True)
prepare()
try:
    run()
except BaseException:
    try:
        shot("zz-failure")
        print(screen_text())
        print(adb("logcat", "-d", "-b", "crash").decode("utf-8", "replace")[-4000:])
    except Exception as e:
        print("could not collect details:", e)
    sys.stdout.flush()
    raise
