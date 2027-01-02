#!/bin/bash
# Drives the launcher on an emulator set up like the Narzo N53 (720x1600, 320 dpi, gesture navigation),
# saves a screenshot after every step, and writes a log. Each step carries on if it fails,
# so one miss never hides what comes after it. Everything lands in out/.
P=in.arceas.titaniumnoir
mkdir -p out

# Every call to the phone has a time limit, so an emulator that stops answering cannot hang the run for good.
# (One did: it died, and "adb logcat -d" then waited for a phone that was never coming back, for 49 minutes.)
ADB=$(command -v adb)
adb() {
  timeout -k 3 "${ADB_LIMIT:-60}" "$ADB" "$@"
  local rc=$?
  if [ "$rc" -eq 124 ] || [ "$rc" -eq 137 ]; then echo "$(date +%T) timed out: adb $*" >> out/stalls.txt; fi
  return "$rc"
}

say() { echo "$(date +%T) $*" | tee -a out/steps.txt; }

# What the phone and the launcher are doing, kept for when something goes wrong.
diag() { # name
  {
    echo "== $1 $(date +%T)"
    adb shell top -b -n 1 -m 8 2>&1 | head -20
    adb shell dumpsys meminfo $P 2>&1 | head -30
    adb shell dumpsys gfxinfo $P 2>&1 | head -24
  } >> out/diag.txt 2>&1
}

# Stops the run early, keeping everything learned so far, when the emulator has died or stopped answering.
FINISHING=0
bail() { # why
  [ "$FINISHING" = 1 ] && return 0
  FINISHING=1
  say "STOP: $1"
  echo "$1" > out/bail.txt
  {
    echo "== free"; free -m
    echo "== processes"; ps -eo pid,rss,pcpu,comm --sort=-rss | head -12
    echo "== kernel log"; timeout 20 sudo -n dmesg 2>&1 | tail -80
  } > out/host_at_stop.txt 2>&1
  if [ "$(timeout 10 "$ADB" get-state 2>&1)" = device ]; then
    diag at_stop
    adb logcat -d -t 1500 > out/logcat_at_stop.txt 2>&1
    launcher_log > out/log.txt 2>&1
    echo stalled > out/alive.txt
  else
    echo "emulator died" > out/alive.txt
  fi
  stop_background
  exit 0
}
trap 'bail "the run was stopped from outside"' TERM INT

stop_background() {
  pkill -f "logcat -v threadtime" 2>/dev/null
  [ -n "$SAMPLER" ] && kill "$SAMPLER" 2>/dev/null
  return 0
}
trap stop_background EXIT

# A picture that is empty, or that the phone could not give, is counted. Three in a row end the run.
SHOT_FAILS=0
shot() {
  local size rc state
  if [ "$FINISHING" = 0 ]; then
    state=$(timeout 15 "$ADB" get-state 2>&1)
    if [ "$state" != device ]; then
      sleep 6
      state=$(timeout 15 "$ADB" get-state 2>&1)
      [ "$state" != device ] && bail "the emulator is gone ($state)"
    fi
    if [ -s out/stalls.txt ] && [ "$(wc -l < out/stalls.txt)" -ge 4 ]; then bail "the phone keeps not answering"; fi
  fi
  adb exec-out screencap -p > "out/$1.png" 2>> out/adb_errors.txt
  rc=$?
  size=$(stat -c %s "out/$1.png" 2>/dev/null || echo 0)
  if [ "$rc" -ne 0 ] || [ "$size" -lt 2000 ]; then
    SHOT_FAILS=$((SHOT_FAILS + 1))
    say "shot $1 FAILED (rc=$rc, $size bytes)"
    [ "$SHOT_FAILS" -ge 3 ] && bail "three pictures in a row failed"
  else
    SHOT_FAILS=0
    say "shot $1"
  fi
}
swipe() { adb shell input swipe "$@"; sleep 1.6; }
key() { adb shell input keyevent "$1"; sleep 1.2; }
focus() { adb shell dumpsys window | grep -m1 mCurrentFocus; }
launcher_log() { adb logcat -d -s TitaniumNoir:I; }

# Takes pictures one after another, as fast as the emulator manages, to catch a move half way through.
# out/frames.txt says when each one was taken.
frames() { # name count
  local i
  for i in $(seq 1 "$2"); do
    adb exec-out screencap -p > "out/$1_$i.png"
    echo "$(date +%T.%N | cut -c1-12) $1_$i" >> out/frames.txt
  done
}

# Everything on the phone moves $1 times slower (1 is normal). The launcher reads the speed when it starts.
pace() {
  local k
  for k in window_animation_scale transition_animation_scale animator_duration_scale; do
    adb shell settings put global $k "$1"
  done
}

# The middle of the first thing on screen whose text or description starts with $1, as "x y".
where() {
  local i
  for i in 1 2 3; do
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb shell test -s /sdcard/ui.xml && break
    sleep 1
  done
  adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -m1 -e "text=\"$1" -e "content-desc=\"$1" |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' |
    awk 'NF == 4 { printf "%d %d", ($1 + $3) / 2, ($2 + $4) / 2 }'
}

# Sets X and Y to where a named thing is. Fails, and says so, when it is not on screen.
at() {
  local p
  p=$(where "$1")
  if [ -z "$p" ]; then say "no '$1' on screen"; return 1; fi
  read -r X Y <<< "$p"
}

tap() { at "$1" || return 1; adb shell input tap "$X" "$Y"; say "tapped $1"; sleep 2; }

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

# Presses and lets go without moving, two ways: one long swipe with no distance, and separate down and up events.
hold_swipe() { adb shell input swipe "$1" "$2" "$1" "$2" 1400; sleep 1.8; }
hold_events() { adb shell input motionevent DOWN "$1" "$2"; sleep 1.4; adb shell input motionevent UP "$1" "$2"; sleep 1.8; }

# Holds the finger on a spot and takes a picture with the finger still down (the Remove button and the menu must be
# there already), then lets go without moving and takes another (the menu stays, the frame of a widget appears).
hold_shot() { # x y name-while-holding [name-after]
  adb shell input motionevent DOWN "$1" "$2"
  sleep 2.6
  shot "$3"
  adb shell input motionevent UP "$1" "$2"
  sleep 1.8
  [ -n "$4" ] && shot "$4"
}

# Backs out of whatever app has the screen until the launcher has it again.
return_home() {
  local i
  for i in 1 2 3 4 5 6 7 8; do
    focus | grep -q "$P" && return 0
    key KEYCODE_BACK
  done
  key KEYCODE_HOME
}

# Stops the launcher and starts it the way the Home button does, then waits for its icons.
restart_launcher() {
  local before i
  before=$(launcher_log | grep -c "icons ready")
  adb shell am force-stop $P
  sleep 2
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME >> out/install.txt 2>&1
  for i in $(seq 1 30); do
    [ "$(launcher_log | grep -c "icons ready")" -gt "$before" ] && break
    sleep 2
  done
  sleep 3
}

say "install"
{
  ADB_LIMIT=240 adb install -r TitaniumNoir.apk
  ADB_LIMIT=240 adb install -r fixture.apk
  adb shell wm size 720x1600
  adb shell wm density 320
  adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural
  adb shell appwidget grantbind --package $P --user 0
  adb shell cmd role add-role-holder --user 0 android.app.role.HOME $P
  adb shell cmd wallpaper set-dim-amount 0.85
  adb shell wm size
  adb shell wm density
  adb shell settings get secure navigation_mode
} > out/install.txt 2>&1
sleep 6

adb logcat -c
# While the run goes on: what the phone says (warnings, and the launcher's own lines), and how much memory the
# computer running the emulator has. If the emulator dies, this is what is left to read.
( timeout 3300 "$ADB" logcat -v threadtime '*:W' TitaniumNoir:I art:I ActivityManager:I 2>&1 | head -c 15000000 > out/logcat_full.txt ) &
( while sleep 4; do echo "$(date +%T) $(free -m | awk '/^Mem:/ {print "used=" $3 " avail=" $7}') emulator_rss_kb=$(ps -eo rss,comm | awk '/qemu/ {print $1; exit}')"; done > out/hostmem.txt 2>&1 ) &
SAMPLER=$!
say "this computer: $(nproc) cpus, $(free -m | awk '/^Mem:/ {print $2}') MB"
# Start it the way the Home button does, as a phone that has it as its home app would.
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME >> out/install.txt 2>&1
for i in $(seq 1 10); do
  launcher_log | grep -q "metrics " && break
  sleep 2
done
if ! launcher_log | grep -q "metrics "; then
  say "the home intent did not reach the launcher, starting it directly"
  adb shell am start -W -n $P/.MainActivity >> out/install.txt 2>&1
fi
for i in $(seq 1 90); do
  launcher_log | grep -q "icons ready" && break
  sleep 2
done
sleep 3

# What the system says is installed, against what the launcher saw. The launcher's count leaves itself out.
system_apps() {
  adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER 2>/dev/null |
    tr -d '\r' | grep -cE '^[[:space:]]*[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+[[:space:]]*$'
}
launcher_apps() { launcher_log | grep "home ready" | tail -1 | grep -o "apps=[0-9]*" | cut -d= -f2; }
adb shell pm list packages > out/packages.txt 2>&1
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER > out/launchers.txt 2>&1
for try in 1 2 3; do
  WANT=$(( $(system_apps) - 1 )); GOT=$(launcher_apps)
  say "system has $WANT launcher apps besides this one, the launcher saw ${GOT:-none} ($(wc -l < out/packages.txt) packages)"
  [ -n "$GOT" ] && [ "$GOT" -ge "$WANT" ] && break
  say "the launcher saw too few apps, starting it again"
  restart_launcher
done
launcher_log > out/startup.txt

# Where the home grid is on this screen, from the launcher's own log.
M=$(grep -m1 "metrics " out/startup.txt)
num() { echo "$M" | grep -o " $1=[0-9]*" | head -1 | cut -d= -f2; }
LEFT=$(num left); TOP=$(num top); CW=$(num cellW); CH=$(num cellH); ST=$(num status)
PILL=$((ST + 14 + 34))   # the middle of the Remove button
say "grid left=$LEFT top=$TOP cell=${CW}x${CH} status=$ST"
cx() { echo $((LEFT + CW * $1 + CW / 2)); }
cy() { echo $((TOP + CH * $1 + 70)); }
# The four tools along the bottom while the home screen is being edited: Widgets, Wallpaper, Icons, Settings.
DOCKTOP=$(num dockTop)
BAR_Y=$((DOCKTOP - 34 + 72))
tool_x() { echo $((18 + 171 * $1 + 85)); }
# Holds on empty space (the edit bar comes up), takes a picture if given a name, then taps the tool.
open_tool() { # tool-number [picture-name]
  adb shell input swipe 580 "$(cy 0)" 580 "$(cy 0)" 1400
  sleep 1.5
  [ -n "$2" ] && shot "$2"
  adb shell input tap "$(tool_x "$1")" "$BAR_Y"
  sleep 2
}

# The emulator's own launcher can be "not responding" while this one takes over; let it wait.
for i in 1 2 3; do
  [ -n "$(where 'Pixel Launcher')" ] && tap "Wait"
done
shot 01_welcome
tap "Later"
shot 02_home
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 && adb shell cat /sdcard/ui.xml | sed 's/>/>\n/g' > out/ui_home.txt

# The drawer once, right away. If the emulator dies here it is the drawer itself; if it only dies at the later
# drawer step, it is something that came between.
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
shot 02a_drawer_first
key KEYCODE_HOME
key KEYCODE_HOME
shot 02b_home_after_drawer

# Pages
swipe 600 "$(cy 2)" 120 "$(cy 2)" 250
shot 03_page2
swipe 600 "$(cy 2)" 120 "$(cy 2)" 250
shot 04_page3
swipe 120 "$(cy 2)" 600 "$(cy 2)" 250
swipe 120 "$(cy 2)" 600 "$(cy 2)" 250
shot 05_back_on_page1
# A swipe can be lost on a busy emulator. The Home key goes back to the first page whatever happens.
if ! at Calendar; then
  say "not back on the first page, using the Home key"
  key KEYCODE_HOME
fi

# Press and hold an app. With the finger still down the Remove button is there and its menu is open beside it;
# letting go without moving leaves the menu. Both ways of holding.
if at Calendar; then
  hold_shot "$X" "$Y" 05a_holding_app 05b_after_hold
  key KEYCODE_BACK
  hold_swipe "$X" "$Y"
  shot 06_app_menu_swipe
  key KEYCODE_BACK
  hold_events "$X" "$Y"
  shot 07_app_menu_events
  key KEYCODE_BACK
fi
launcher_log > out/after_menu.txt

# Open an app and come back
if tap "Settings"; then
  sleep 3
  shot 08_settings_app
  key KEYCODE_BACK
  sleep 1
  shot 09_back_from_settings
fi

# Move an app to an empty cell, then drop another one onto it: they become a folder
if at Calendar; then
  drag "$X" "$Y" "$(cx 2)" "$(cy 3)" 10_dragging
  shot 11_dropped
  # An icon in the upper half of the screen gets its menu below it.
  if at Calendar; then
    hold_events "$X" "$Y"
    shot 11b_menu_upper_half
    key KEYCODE_BACK
  fi
fi
if at Settings; then
  drag "$X" "$Y" "$(cx 2)" "$(cy 3)" 12_joining
  shot 13_folder_made
fi
if at Folder; then
  adb shell input tap "$X" "$Y"; sleep 2
  shot 14_folder_open
  launcher_log | grep "folder card" > out/folder_card.txt
  # The name on top of the folder is what is tapped to rename it.
  if at Folder; then
    adb shell input tap "$X" "$Y"; sleep 2
    adb shell input keyevent KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL
    adb shell input text Work
    sleep 1.5
    shot 15_renaming
    tap "Save"
    shot 16_renamed
  fi
  key KEYCODE_BACK
  sleep 1
  shot 16b_folder_closed
fi

# A folder that comes with the layout
if at Google; then
  adb shell input tap "$X" "$Y"; sleep 2
  shot 17_google_folder
  key KEYCODE_BACK
fi

# The drawer
diag before_drawer
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
diag after_drawer
shot 18_drawer
if tap "Enter an app name"; then
  adb shell input text ch
  sleep 1.5
  shot 19_search
  adb shell input keyevent KEYCODE_DEL KEYCODE_DEL
  sleep 1.5
fi
adb shell input motionevent DOWN 699 700
adb shell input motionevent MOVE 699 760
sleep 0.8
shot 20_letter_strip
adb shell input motionevent UP 699 760
sleep 1.5

# Hold an app in the drawer: its menu, then add it to the home screen
if at Maps; then
  hold_events "$X" "$Y"
  shot 21_drawer_menu
  tap "Add to home" && {
    sleep 1
    shot 22_added_from_menu
  }
fi

# Drag an app from the drawer onto the home screen
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
shot 23a_drawer_opened
if at YouTube; then
  drag "$X" "$Y" "$(cx 1)" "$(cy 2)" 23_drawer_drag
  shot 24_after_drawer_drag
fi

# Back to a plain home screen (this also closes the drawer if a step above left it open)
key KEYCODE_HOME
key KEYCODE_HOME

# Drag the folder onto the Remove pill
if at Work; then
  drag "$X" "$Y" 360 "$PILL" 25_to_remove
  shot 26_after_remove
fi

# Home button goes to the first page
key KEYCODE_HOME
shot 27_after_home_key

# A long press on empty space edits the home screen: no menu, four tools along the bottom. A tap on empty space ends it.
swipe 580 "$(cy 0)" 580 "$(cy 0)" 1400
shot 26a_edit_mode
adb shell input tap 580 "$(cy 0)"
sleep 1.5
shot 26b_edit_left
# The Widgets tool opens the usual widget panel: every app with widgets, a picture of each.
open_tool 0 26c_edit_again
shot 26d_widget_panel
adb shell input swipe 360 1300 360 750 300
sleep 1
shot 26e_widget_panel_scrolled
key KEYCODE_BACK
sleep 1.5
shot 26f_panel_closed
launcher_log | grep -E "editing|hold on empty" > out/editing.txt

# Settings, and the widget setup. Gmail's own setup screen may take over, so back out of it like a user could.
open_tool 3
shot 28_settings
if tap "Set up my widgets"; then
  for i in 1 2 3 4 5 6 7 8 9 10; do
    sleep 4
    if focus | grep -q "$P"; then
      launcher_log | grep -q "setup finished" && break
    else
      shot "29_setup_other_app_$i"
      key KEYCODE_HOME
    fi
  done
  sleep 2
  shot 30_widgets_page1
  swipe 600 "$(cy 2)" 120 "$(cy 2)" 250
  shot 31_widgets_page2
  swipe 600 "$(cy 2)" 120 "$(cy 2)" 250
  shot 32_widgets_page3
  swipe 120 "$(cy 2)" 600 "$(cy 2)" 250
  swipe 120 "$(cy 2)" 600 "$(cy 2)" 250
fi
adb shell dumpsys appwidget > out/appwidget.txt 2>&1

# A real widget: held, it is picked up with the Remove button at once and no menu; let go, it shows a frame.
hold_shot 224 $((TOP + CH)) 33_widget_held 33b_widget_frame
# Drag the dot on the frame's right edge one cell to the left (to the right is where Maps is, so it could not grow),
# then the dot on the bottom edge one cell up. Both must be taken: the widget gets smaller each time.
RX=$((LEFT + 3 * CW - 10))
adb shell input swipe "$RX" $((TOP + CH)) $((RX - CW)) $((TOP + CH)) 500
sleep 1.5
shot 34_widget_narrower
BX=$((LEFT + CW))
BY=$((TOP + 2 * CH - 10))
adb shell input swipe "$BX" "$BY" "$BX" $((BY - CH)) 500
sleep 1.5
shot 34_widget_resized
launcher_log | grep -E "resize frame|widget resized" > out/resize.txt
adb shell input tap 600 $((TOP + 3 * CH))
sleep 1.5
shot 35_frame_gone

# Open an app, press Home: the same launcher screen comes back, with everything still in place
if tap "Phone"; then
  sleep 3
  key KEYCODE_HOME
  sleep 2
  shot 36_after_home_key_from_app
fi
launcher_log | grep -c "closing the older launcher screen" > out/older_screens.txt
shot 37_end

# New apps carry a green dot until they are opened: the test app was installed a minute ago, so it has one.
# Below: a long press shows an app's own shortcuts (Maps has Home and Work), and one of them starts.
# Then open the test app and come back: the dot must be gone from the drawer.
key KEYCODE_HOME
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
if ! at "Enter an app name"; then
  say "the drawer did not open, swiping again"
  swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
fi
shot 39_drawer_with_new_dots
sleep 1

# Finds a tile for $1 where it should be if the accessibility dump leaves it out: "x y" of the fallback.
# (The dump of the drawer sometimes misses a tile or two, although they are on screen and work.)
find_or() {
  if ! at "$1"; then
    X=$2; Y=$3
    say "using $X,$Y for '$1'"
  fi
}
launcher_log | grep "new-app dots" > out/dots_before.txt

# Holds until the launcher says it opened the menu: on a busy emulator now and then a hold comes up empty.
hold_menu() {
  local before i
  before=$(launcher_log | grep -c "menu open beside it")
  for i in 1 2 3; do
    hold_events "$1" "$2"
    [ "$(launcher_log | grep -c "menu open beside it")" -gt "$before" ] && return 0
    say "hold $i did not open the menu"
  done
  return 1
}

# An app's own shortcuts sit above the usual rows in its menu. Maps has two, Home and Work: start one.
find_or Maps 224 $((ST + 12 + 166 * 3 + 83))
hold_menu "$X" "$Y"
shot 40_app_menu_with_shortcut
if tap "Home"; then
  sleep 4
  shot 41_shortcut_started
fi
key KEYCODE_HOME
key KEYCODE_HOME
launcher_log | grep "shortcut" > out/shortcuts.txt

# Open the test app from the drawer: its green dot goes, and so does its twin's (same app, second icon).
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
if ! at "Enter an app name"; then
  say "the drawer did not open, swiping again"
  swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
fi
find_or "A Art" 92 $((ST + 12 + 166 + 83))
adb shell input tap "$X" "$Y"
say "tapped A Art in the drawer"
sleep 3
shot 43_new_app_opened
key KEYCODE_HOME
key KEYCODE_HOME
sleep 2
launcher_log | grep "new-app dots" > out/dots_after.txt
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
sleep 1
shot 45_drawer_dots_gone
key KEYCODE_HOME
key KEYCODE_HOME

# Swipe down on an empty part of the home screen: the notifications come down, like on the Realme.
swipe 640 "$(cy 2)" 640 $(( $(cy 2) + 560 )) 200
sleep 1
shot 46_notifications
launcher_log | grep "notifications" > out/shade.txt
adb shell cmd statusbar collapse
sleep 1
key KEYCODE_HOME
shot 47_after_notifications

# Icon style: the Icons tool of the edit bar, then one of the styles. Every icon is drawn again in it.
level_to() { # name [picture-name]
  local before i
  before=$(launcher_log | grep -c "icons ready")
  open_tool 2
  if ! at "$1"; then
    say "the style sheet did not open, trying once more"
    key KEYCODE_HOME
    open_tool 2
  fi
  [ -n "$2" ] && shot "$2"
  tap "$1" || return 1
  for i in $(seq 1 60); do
    [ "$(launcher_log | grep -c "icons ready")" -gt "$before" ] && break
    sleep 1
  done
  sleep 2
}
key KEYCODE_HOME
level_to Obsidian 50_style_sheet
shot 51_style_obsidian
level_to Smoky
shot 52_style_smoky
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
sleep 1
shot 53_drawer_smoky
key KEYCODE_HOME
key KEYCODE_HOME
level_to Titanium
shot 54_style_titanium
level_to Original
shot 55_style_original
level_to Anodized
shot 56_style_anodized
swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
sleep 1
shot 57_drawer_anodized
key KEYCODE_HOME
key KEYCODE_HOME
launcher_log | grep "icon style" > out/styles.txt

# Slow motion: everything moves six times slower, so the pictures catch each move half way through.
# The launcher is started again so that it reads the slower speed.
pace 6
restart_launcher
say "slow motion: animator scale $(adb shell settings get global animator_duration_scale)"
adb shell settings put secure long_press_timeout 1500
if at Phone; then
  # A finger resting on an icon presses it in; letting go (here, the touch is cancelled) springs it back.
  adb shell input motionevent DOWN "$X" "$Y"
  sleep 0.3
  shot 60_press_in
  adb shell input motionevent CANCEL "$X" "$Y"
  frames 61_press_out 3
  adb shell input motionevent UP "$X" "$Y"
  sleep 3
fi
adb shell settings put secure long_press_timeout 400

if at Chrome || at Phone; then
  # Hold an icon at the bottom and let go: the menu grows out of it, above it.
  adb shell input motionevent DOWN "$X" "$Y"
  sleep 1.4
  adb shell input motionevent UP "$X" "$Y"
  frames 62_menu_opening 8
  sleep 6
  shot 63_menu_open
  adb shell input keyevent KEYCODE_BACK
  frames 64_menu_closing 4
  sleep 5
fi
launcher_log | grep "menu card" > out/menu_card.txt

# Pull the drawer up, and push it away again.
adb shell input swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
frames 65_drawer_opening 12
sleep 8
shot 66_drawer_open
adb shell input swipe 600 400 600 1100 250
frames 67_drawer_closing 8
sleep 6

# Turn the pages.
adb shell input swipe 600 "$(cy 2)" 120 "$(cy 2)" 250
frames 68_page_turning 8
sleep 5
adb shell input swipe 120 "$(cy 2)" 600 "$(cy 2)" 250
sleep 5

# The other page effects, chosen in Settings, Page effect. Choosing one shows it at once by turning a page and back.
effect_to() { # effect-name picture-name [sheet-picture-name]
  adb shell input swipe 580 "$(cy 0)" 580 "$(cy 0)" 1600
  sleep 4
  adb shell input tap "$(tool_x 3)" "$BAR_Y"
  sleep 4
  tap "Page effect" || return 1
  sleep 3
  [ -n "$3" ] && shot "$3"
  tap "$1" || return 1
  frames "$2" 8
  sleep 8
}
effect_to Zoom 68z_zoom_demo
adb shell input swipe 600 "$(cy 2)" 120 "$(cy 2)" 250
frames 68z_zoom_turning 8
sleep 6
adb shell input swipe 120 "$(cy 2)" 600 "$(cy 2)" 250
sleep 6
effect_to Slide 68s_slide_demo
adb shell input swipe 600 "$(cy 2)" 120 "$(cy 2)" 250
frames 68s_slide_turning 8
sleep 6
adb shell input swipe 120 "$(cy 2)" 600 "$(cy 2)" 250
sleep 6
effect_to Fold 68f_fold_demo
effect_to Cascade 68c_cascade_demo 68c_effect_sheet
sleep 4

# Editing: hold on empty space and the pages shrink while the tools come up; the Back key puts it away.
adb shell input swipe 580 "$(cy 0)" 580 "$(cy 0)" 1800 &
HOLDING=$!
sleep 0.6
frames 75_edit_opening 6
wait $HOLDING
sleep 4
shot 75_edit_open
adb shell input keyevent KEYCODE_BACK
frames 75_edit_closing 4
sleep 5

# Carry an icon to an empty cell and let go: it flies in from where the finger let go and settles.
if at YouTube; then
  CX=$X; CY=$Y; TX=$(cx 4); TY=$(cy 3)
  adb shell input motionevent DOWN "$CX" "$CY"
  sleep 1.4
  for i in 1 2 3 4 5 6; do
    adb shell input motionevent MOVE $((CX + (TX - CX) * i / 6)) $((CY + (TY - CY) * i / 6))
  done
  sleep 1
  shot 76_carrying
  adb shell input motionevent UP "$TX" "$TY"
  frames 76_drop_settle 6
  sleep 5
fi

# Open a folder, then close it.
# (The Google folder is where the layout put it, bottom left. It is found by place, because by now the real
# Google search widget has the same name.)
adb shell input tap "$(cx 0)" "$(cy 5)"
frames 69_folder_opening 8
sleep 5
adb shell input keyevent KEYCODE_BACK
frames 70_folder_closing 4
sleep 5

# Open an app from its icon: it should grow out of the icon. Then come back home.
if at Phone; then
  adb shell input tap "$X" "$Y"
  frames 71_app_opening 8
  sleep 6
  adb shell input keyevent KEYCODE_HOME
  frames 72_coming_home 8
  sleep 6
fi
shot 73_slow_motion_end
pace 1
key KEYCODE_HOME

# Accent colour: Settings, Accent colour, Violet. The launcher starts again in the new colour; then back to Ice.
open_tool 3 80_settings_sheet
if tap "Accent colour"; then
  shot 81_accent_sheet
  if tap "Violet"; then
    sleep 10
    shot 82_home_violet
    swipe 600 "$(cy 2)" 600 $((TOP / 2 + 120)) 250
    sleep 1
    shot 83_drawer_violet
    key KEYCODE_HOME
    key KEYCODE_HOME
    open_tool 3
    tap "Accent colour" && tap "Ice"
    sleep 10
    shot 84_home_ice_again
  fi
fi
launcher_log | grep "accent colour" > out/accent.txt
key KEYCODE_HOME

# Kill the launcher and start it again the way Home does: the layout and the real widgets must come back as they were.
restart_launcher
shot 38_after_restart

# And once more, looking at the very first moment: the home screen must be there with its icons, not empty.
adb shell run-as $P ls -la files cache/icons > out/kept_files.txt 2>&1
adb shell am force-stop $P
sleep 2
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME > out/coldstart.txt 2>&1
shot 48_cold_start_first_moment
sleep 1
launcher_log | grep "home shown from the kept list" | tail -1 >> out/coldstart.txt
sleep 6
shot 49_cold_start_settled

launcher_log > out/log.txt
adb logcat -d -s AndroidRuntime:E >> out/log.txt
adb shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" > out/focus.txt 2>&1
if adb shell pidof $P | grep -q . && ! grep -q "Process: $P" out/log.txt; then
  echo alive > out/alive.txt
else
  echo dead > out/alive.txt
fi
say "done: $(cat out/alive.txt)"
exit 0
