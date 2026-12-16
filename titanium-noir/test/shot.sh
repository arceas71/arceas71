set -e
adb install TitaniumNoir.apk
adb install fixture.apk
adb shell appwidget grantbind --package in.arceas.titaniumnoir --user 0
adb shell am start -W -n in.arceas.titaniumnoir/.MainActivity
sleep 90
# tap whatever on screen carries this text
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  set -- $(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -i -m1 "text=\"$1" | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
  adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
  sleep 5
}
tap Widgets
tap "Add a widget"
tap Clock
adb exec-out screencap -p > home.png
tap "All apps"
adb exec-out screencap -p > drawer.png
adb shell pidof in.arceas.titaniumnoir
