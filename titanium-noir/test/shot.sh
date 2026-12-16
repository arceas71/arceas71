set -e
adb install TitaniumNoir.apk
adb install fixture.apk
adb shell appwidget grantbind --package in.arceas.titaniumnoir --user 0
adb shell am start -W -n in.arceas.titaniumnoir/.MainActivity
sleep 90
set -- $(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tr x ' ')
W=$1; H=$2
adb exec-out screencap -p > home.png
adb shell input swipe $((W*4/5)) $((H/3)) $((W/5)) $((H/3)) 200; sleep 3
# long-press empty space, add a widget
adb shell input swipe $((W/2)) $((H/3)) $((W/2)) $((H/3)) 1200; sleep 3
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -m1 "text=\"$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
  [ -n "$b" ] || return 1
  echo $b | { read a c d e; adb shell input tap $(((a + d) / 2)) $(((c + e) / 2)); }
  sleep 4
}
tap "Add a widget"
for i in 1 2 3 4 5 6; do tap "Google: Search" && break; adb shell input swipe $((W/2)) $((H*7/10)) $((W/2)) $((H*3/10)) 300; sleep 1; done
adb exec-out screencap -p > page2.png
adb shell input swipe $((W/2)) $((H*7/10)) $((W/2)) $((H/5)) 200; sleep 3
adb exec-out screencap -p > drawer.png
adb shell pidof in.arceas.titaniumnoir
