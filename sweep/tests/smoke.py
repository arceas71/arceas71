"""Drives the installed app on an Android emulator and checks what really happens to files.

Run from the sweep/ folder after `gradle assembleRelease assembleDebug`. Screenshots go to shots/.

Phase 1 tests the release APK, the one that gets published, and lets it talk to the real VirusTotal.
Phase 2 swaps in the debug build, because only a debug build accepts test settings, and points its
virus scan at a fake VirusTotal running on this machine.
"""
import hashlib, http.server, json, os, re, subprocess, sys, tempfile, threading, time
import xml.etree.ElementTree as ET

PKG = "com.arceas.sweep"
RELEASE = "app/build/outputs/apk/release/app-release.apk"
DEBUG = "app/build/outputs/apk/debug/app-debug.apk"
BAIT = "testapp/build/outputs/apk/debug/testapp-debug.apk"
WA = "/sdcard/Android/media/com.whatsapp/WhatsApp"
CACHE = "/sdcard/Android/data/com.arceas.sweeptestapp/cache"
KEY = "0123456789abcdef" * 4


def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True).stdout


def sh(command):
    return adb("shell", command).decode("utf-8", "replace")


def exists(path):
    return subprocess.run(["adb", "shell", "ls '%s'" % path], capture_output=True).returncode == 0


def dump():
    xml = ""
    for _ in range(10):
        try:
            adb("shell", "rm -f /data/local/tmp/ui.xml")
            adb("shell", "uiautomator", "dump", "/data/local/tmp/ui.xml")
            xml = adb("shell", "cat", "/data/local/tmp/ui.xml").decode("utf-8", "replace")
            return ET.fromstring(xml)
        except (subprocess.CalledProcessError, ET.ParseError):
            time.sleep(1)
    raise AssertionError("could not read the screen: " + xml[:3000])


def centre(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    return (x1 + x2) // 2, (y1 + y2) // 2


def nodes():
    """(text, x, y, resource id) for everything with text on screen."""
    found = []
    for node in dump().iter("node"):
        if node.get("text"):
            x, y = centre(node)
            found.append((node.get("text"), x, y, node.get("resource-id", "")))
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
    raise AssertionError("not on screen: " + label + "\n" + screen_text())


def tap(label, scroll=False):
    touch(*find(label, scroll))


def wait_for(*labels, tries=30):
    """Waits until any of the labels appears anywhere in the text on screen; returns which one."""
    for _ in range(tries):
        text = screen_text()
        for label in labels:
            if label in text:
                return label
        time.sleep(2)
    raise AssertionError("none of %s on screen\n%s" % (labels, screen_text()))


def press(button):
    """Taps a dialog button, whatever capitals the theme draws it in."""
    for _ in range(10):
        for text, x, y, ident in nodes():
            if text.lower() == button.lower() and ident.startswith("android:id/button"):
                return touch(x, y)
        time.sleep(1)
    raise AssertionError("no dialog button: " + button + "\n" + screen_text())


def tap_text_box():
    for node in dump().iter("node"):
        if node.get("class") == "android.widget.EditText":
            return touch(*centre(node))
    raise AssertionError("no text box on screen\n" + screen_text())


def keyboard_showing():
    return any("inputmethod" in n.get("package", "") for n in dump().iter("node"))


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


def check_health(which):
    log = adb("logcat", "-d").decode("utf-8", "replace")
    assert "ANR in " + PKG not in log, which + " stopped responding"
    crash = adb("logcat", "-d", "-b", "crash").decode("utf-8", "replace")
    assert PKG not in crash, crash


# ---------- a fake VirusTotal, for phase 2 ----------

class Mock(http.server.BaseHTTPRequestHandler):
    answers = {}   # sha256 -> (malicious, suspicious, undetected, threat name); missing = never seen
    asked = []

    def do_GET(self):
        sha = self.path.rsplit("/", 1)[-1]
        if self.headers.get("x-apikey") != KEY:
            return self.reply(401, {"error": {"code": "WrongCredentialsError"}})
        Mock.asked.append(sha)
        found = Mock.answers.get(sha)
        if found is None:
            return self.reply(404, {"error": {"code": "NotFoundError"}})
        malicious, suspicious, undetected, label = found
        attributes = {"last_analysis_stats": {"harmless": 0, "type-unsupported": 2, "suspicious": suspicious,
                                              "confirmed-timeout": 0, "timeout": 0, "failure": 0,
                                              "malicious": malicious, "undetected": undetected}}
        if label:
            attributes["popular_threat_classification"] = {"suggested_threat_label": label}
        self.reply(200, {"data": {"id": sha, "type": "file", "attributes": attributes}})

    def reply(self, code, body):
        data = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("content-type", "application/json")
        self.send_header("content-length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


# ---------- phase 1: the release build ----------

def prepare():
    step("install the release build and make test files")
    adb("install", "-r", RELEASE)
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


def run_release():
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
    tap("Security check", scroll=True)
    find("APK files", scroll=True)
    page = whole_page()
    shot("4-security")
    for wanted in ("CHECK NOW · Wedding Invitation.apk", "In WhatsApp", "installer.apk",
                   "CHECK NOW · Risky Test App", "Can read or send SMS", "Use Virus scan on the home screen"):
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
    tap("Apps and cache", scroll=True)
    find("Clear all apps")
    find("Risky Test App", scroll=True)
    top()
    shot("6-apps")
    assert exists(CACHE + "/blob"), "test cache file missing"
    tap("Clear all apps")
    time.sleep(3)
    shot("6b-clear-cache")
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
    tap("Battery and speed", scroll=True)
    page = whole_page()
    for wanted in ("Battery ", "Memory", "Storage", "Screen timeout: Never", "Auto-sync", "Location"):
        assert wanted in page, wanted + "\n" + page
    shot("7-battery")
    back()

    step("virus scan: the real VirusTotal turns down a made-up key")
    tap("Virus scan", scroll=True)
    find("Paste my key")
    shot("9-virus-start")
    tap("Paste my key")
    find("VirusTotal key")
    tap_text_box()
    adb("shell", "input", "text", KEY)
    time.sleep(1)
    if keyboard_showing():
        back()  # closes the keyboard, not the box
    shot("9b-virus-key")
    press("Save")
    find("Key saved")
    tap("Scan risky apps and APK files")
    answer = wait_for("did not accept your key", "Could not reach VirusTotal", "limit is used up", tries=60)
    shot("9c-virus-answer")
    if answer != "did not accept your key":
        print("WARNING: the real VirusTotal gave '%s' instead of turning the made-up key down, "
              "so the wrong-key answer was not exercised" % answer)
    tap("Change or remove key", scroll=True)
    press("Remove key")
    find("Paste my key")
    back()
    check_health("release build")


# ---------- phase 2: the debug build and a fake VirusTotal ----------

def use_test_settings(base):
    xml = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
           '    <string name="vtkey">%s</string>\n    <string name="vt_base">%s</string>\n'
           '    <long name="vt_gap" value="0" />\n</map>\n') % (KEY, base)
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "run-as %s mkdir -p shared_prefs" % PKG)
    subprocess.run(["adb", "shell", "run-as %s sh -c 'cat > shared_prefs/sweep.xml'" % PKG],
                   input=xml.encode(), check=True, capture_output=True)
    written = adb("shell", "run-as %s cat shared_prefs/sweep.xml" % PKG).decode()
    assert KEY in written and base in written, written


def run_mock():
    step("debug build, files with known answers, and a fake VirusTotal")
    adb("logcat", "-c")
    adb("uninstall", PKG)
    adb("install", "-r", DEBUG)
    adb("shell", "appops", "set", PKG, "MANAGE_EXTERNAL_STORAGE", "allow")
    adb("shell", "appops", "set", PKG, "GET_USAGE_STATS", "allow")
    work = tempfile.mkdtemp()
    files = {"installer.apk": b"unknown-file-1\n", "clean.apk": b"clean-file-2\n",
             "suspicious.apk": b"suspicious-file-3\n", "low.apk": b"low-file-4\n"}
    for name, data in files.items():
        local = os.path.join(work, name)
        with open(local, "wb") as f:
            f.write(data)
        adb("push", local, "/sdcard/Download/" + name)
    sh("mkdir -p '%s/Media/WhatsApp Documents'" % WA)
    adb("push", BAIT, WA + "/Media/WhatsApp Documents/Wedding Invitation.apk")
    with open(BAIT, "rb") as f:
        bait = hashlib.sha256(f.read()).hexdigest()   # the same bytes as the installed Risky Test App
    Mock.answers = {
        bait: (31, 0, 39, "trojan.smsspy/test"),
        hashlib.sha256(files["clean.apk"]).hexdigest(): (0, 0, 70, ""),
        hashlib.sha256(files["suspicious.apk"]).hexdigest(): (3, 1, 66, ""),
        hashlib.sha256(files["low.apk"]).hexdigest(): (1, 0, 69, ""),
    }
    Mock.asked = []
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 8089), Mock)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        use_test_settings("http://10.0.2.2:8089/api/v3/")
        adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
        find("Duplicate files")

        step("virus scan: every kind of answer")
        tap("Virus scan", scroll=True)
        find("Key saved")
        shot("10-virus-start")
        tap("Scan risky apps and APK files")
        find("6 of 6 checked")
        page = whole_page()
        shot("10b-virus-results")
        summary = "6 of 6 checked: 2 dangerous, 1 suspicious, 1 low risk, 1 clean, 1 unknown to VirusTotal."
        for wanted in (summary, "DANGEROUS · Wedding Invitation.apk", "DANGEROUS · Risky Test App",
                       "31 of 70 engines flag this", "trojan.smsspy/test", "In WhatsApp",
                       "Suspicious · suspicious.apk", "4 of 70 engines flag this", "Low risk · low.apk",
                       "Unknown · installer.apk", "Show 1 clean file"):
            assert wanted in page, wanted + "\n" + page
        assert page.index("DANGEROUS ·") < page.index("Suspicious ·") < page.index("Low risk ·") \
            < page.index("Unknown ·"), "results are not in order of danger\n" + page
        assert "Clean · clean.apk" not in page, "clean files should wait behind a button\n" + page
        assert len(Mock.asked) == 5, "one question per different file: %s" % Mock.asked

        tap("Show 1 clean file", scroll=True)
        find("Clean · clean.apk", scroll=True)
        top()
        tap("DANGEROUS · Risky Test App", scroll=True)
        find("Open VirusTotal report")
        menu = screen_text()
        assert "Uninstall" in menu and "App settings" in menu, menu
        shot("10c-virus-menu")
        back()
        tap("DANGEROUS · Wedding Invitation.apk", scroll=True)
        find("Open VirusTotal report")
        menu = screen_text()
        assert "Delete this file" in menu and "Uninstall" not in menu, menu
        back()

        step("virus scan: a second scan reuses the saved answers")
        tap("Scan again", scroll=True)
        find("6 of 6 checked", scroll=True)
        assert len(Mock.asked) == 5, "saved answers were not reused: %s" % Mock.asked
        back()

        step("apps not opened in 30 days (clock moved 40 days ahead)")
        adb("root")
        adb("wait-for-device")
        time.sleep(3)
        sh("settings put global auto_time 0")
        later = int(sh("date +%s")) + 40 * 86400
        sh("date -u " + time.strftime("%m%d%H%M%Y.%S", time.gmtime(later)))
        assert int(sh("date +%s")) >= later - 120, "clock did not move"
        tap("Apps and cache", scroll=True)
        find("Not opened in 30 days")
        time.sleep(3)
        page = whole_page()
        shot("11-unused")
        assert page.index("Not opened in 30 days") < page.index("Risky Test App") < page.index("Most cache"), page
        check_health("debug build")
    finally:
        server.shutdown()


os.makedirs("shots", exist_ok=True)
try:
    prepare()
    run_release()
    run_mock()
    print("SMOKE PASSED")
except BaseException:
    try:
        shot("zz-failure")
        print(screen_text())
        print(adb("logcat", "-d", "-b", "crash").decode("utf-8", "replace")[-4000:])
        print("questions the fake VirusTotal received:", Mock.asked)
    except Exception as e:
        print("could not collect details:", e)
    sys.stdout.flush()
    raise
