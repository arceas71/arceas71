"""Drives the installed app on an emulator: opens each screen, deletes a duplicate, saves screenshots."""
import re, subprocess, time, os, sys

def adb(*a):
    return subprocess.run(["adb", *a], check=True, capture_output=True).stdout

def ui():
    adb("shell", "uiautomator", "dump", "/data/local/tmp/ui.xml")
    return adb("shell", "cat", "/data/local/tmp/ui.xml").decode()

def find(label, tries=15):
    for _ in range(tries):
        for node in re.findall(r"<node [^>]*>", ui()):
            t = re.search(r' text="([^"]*)"', node).group(1)
            if t.startswith(label):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", re.search(r'bounds="([^"]*)"', node).group(1)))
                return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(2)
    sys.exit("not on screen: " + label)

def tap(label):
    x, y = find(label)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(2)

def shot(name):
    open("shots/%s.png" % name, "wb").write(adb("exec-out", "screencap", "-p"))

def exists(path):
    return subprocess.run(["adb", "shell", "ls", path], capture_output=True).returncode == 0

os.makedirs("shots", exist_ok=True)
pkg = "com.arceas.sweep"
adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
adb("shell", "appops", "set", pkg, "MANAGE_EXTERNAL_STORAGE", "allow")
adb("shell", "appops", "set", pkg, "GET_USAGE_STATS", "allow")
adb("shell", "echo hello-duplicate > /sdcard/Download/original.txt")
time.sleep(2)
adb("shell", "cp /sdcard/Download/original.txt /sdcard/Download/second.txt")
adb("shell", "echo x > /sdcard/Download/old.log")
adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", pkg + "/.MainActivity")
find("Duplicate files"); shot("1-home")

tap("Duplicate files"); find("Delete ticked"); shot("2-duplicates")
tap("Delete ticked"); find("Delete 1 files?"); tap("DELETE" if 'text="DELETE"' in ui() else "Delete")
time.sleep(3)
assert exists("/sdcard/Download/original.txt"), "original was removed"
assert not exists("/sdcard/Download/second.txt"), "copy was not removed"
adb("shell", "input", "keyevent", "4"); time.sleep(2)

tap("Junk and large"); find("Delete ticked"); find("Download/old.log"); shot("3-junk")
adb("shell", "input", "keyevent", "4"); time.sleep(2)
tap("Security check"); find("Open Play Protect"); shot("4-security")
adb("shell", "input", "keyevent", "4"); time.sleep(2)
tap("Battery and speed"); find("Memory"); shot("5-battery")

crash = adb("logcat", "-d", "-b", "crash").decode()
assert pkg not in crash, crash
print("SMOKE PASSED")
