#!/bin/bash
# Drives the launcher on an emulator set up like the Narzo N53 (720x1600, 320 dpi, gesture navigation),
# saves a screenshot after every step, and writes a log. Each step carries on if it fails,
# so one miss never hides what comes after it. Everything lands in out/.
P=in.arceas.titaniumnoir
mkdir -p out

say() { echo "$(date +%T) $*" | tee -a out/steps.txt; }
shot() { adb exec-out screencap -p > "out/$1.png"; say "shot $1"; }
swipe() { adb shell input swipe "$@"; sleep 1.6; }
key() { adb shell input keyevent "$1"; sleep 1.2; }

# Taps the first thing on screen whose text starts with $1.
tap() {
  local label="$1" b a c d e
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -m1 "text=\"$label" |
      sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/')
  case "$b" in
    *[!0-9\ ]*|"") say "no '$label' on screen"; return 1 ;;
  esac
  read -r a c d e <<< "$b"
  adb shell input tap $(((a + d) / 2)) $(((c + e) / 2))
  say "tapped $label"
  sleep 2
}

# Holds the finger on a spot, then slides it to another, takes a picture while still holding, and lets go.
drag() { # from-x from-y to-x to-y [picture name]
  local i
  adb shell input motionevent DOWN "$1" "$2"
  sleep 1.4
  for i in 1 2 3 4 5 6; do
    adb shell input motionevent MOVE $(($1 + ($3 - $1) * i / 6)) $(($2 + ($4 - $2) * i / 6))
  done
  sleep 0.8
  [ -n "$5" ] && shot "$5"
  adb shell input motionevent UP "$3" "$4"
  sleep 2
}

# Centre of a home cell (column, row) on a 720x1600 screen.
cx() { echo $((20 + 136 * $1 + 68)); }
cy() { echo $((120 + 189 * $1 + 70)); }

say "install"
{
  adb install -r TitaniumNoir.apk
  adb install -r fixture.apk
  adb shell wm size 720x1600
  adb shell wm density 320
  adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural
  adb shell appwidget grantbind --package $P --user 0
  adb shell cmd role add-role-holder --user 0 android.app.role.HOME $P
  adb shell wm size
  adb shell wm density
  adb shell settings get secure navigation_mode
} > out/install.txt 2>&1
sleep 6

adb logcat -c
adb shell am start -W -n $P/.MainActivity >> out/install.txt 2>&1
for i in $(seq 1 90); do
  adb logcat -d -s TitaniumNoir:I | grep -q "icons ready" && break
  sleep 2
done
sleep 3
adb logcat -d -s TitaniumNoir:I > out/startup.txt

shot 01_welcome
tap "Later"
shot 02_home

# Pages
swipe 600 700 120 700 250
shot 03_page2
swipe 600 700 120 700 250
shot 04_page3
swipe 120 700 600 700 250
swipe 120 700 600 700 250
shot 05_back_on_page1

# Menu for an app on the home screen (press and hold, let go)
swipe "$(cx 2)" "$(cy 5)" "$(cx 2)" "$(cy 5)" 1400
shot 06_app_menu
key KEYCODE_BACK

# Move an app to an empty cell
drag "$(cx 2)" "$(cy 5)" "$(cx 2)" "$(cy 3)" 07_dragging
shot 08_dropped

# Drop one app onto another: they become a folder
drag "$(cx 3)" "$(cy 5)" "$(cx 2)" "$(cy 3)" 09_joining
shot 10_folder_made
adb shell input tap "$(cx 2)" "$(cy 3)"
sleep 2
shot 11_folder_open
key KEYCODE_BACK

# A folder that comes with the layout
adb shell input tap "$(cx 0)" "$(cy 5)"
sleep 2
shot 12_google_folder
key KEYCODE_BACK

# The drawer
swipe 600 700 600 250 250
shot 13_drawer
adb shell input tap 326 108
sleep 1
adb shell input text ch
sleep 1.5
shot 14_search
adb shell input keyevent KEYCODE_DEL KEYCODE_DEL
sleep 1.5
adb shell input motionevent DOWN 699 700
adb shell input motionevent MOVE 699 760
sleep 0.8
shot 15_letter_strip
adb shell input motionevent UP 699 760
sleep 1.5
swipe 92 306 92 306 1400
shot 16_drawer_menu
key KEYCODE_BACK
drag 92 306 "$(cx 1)" "$(cy 2)" 17_drawer_drag
shot 18_after_drawer_drag

# Home button goes to the first page
key KEYCODE_HOME
shot 19_after_home_key

# Settings and the widget setup
swipe 560 650 560 650 1400
shot 20_settings
tap "Set up my widgets"
sleep 8
shot 21_widgets_page1
swipe 600 700 120 700 250
shot 22_widgets_page2
swipe 600 700 120 700 250
shot 23_widgets_page3
swipe 120 700 600 700 250
swipe 120 700 600 700 250
adb shell dumpsys appwidget > out/appwidget.txt 2>&1

# Menu for a widget
swipe 200 300 200 300 1400
shot 24_widget_menu
tap "Resize"
shot 25_widget_resize
key KEYCODE_BACK
shot 26_end

adb logcat -d -s TitaniumNoir:I AndroidRuntime:E > out/log.txt
adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" > out/focus.txt 2>&1
if adb shell pidof $P | grep -q . && ! grep -q "Process: $P" out/log.txt; then
  echo alive > out/alive.txt
else
  echo dead > out/alive.txt
fi
say "done: $(cat out/alive.txt)"
exit 0
