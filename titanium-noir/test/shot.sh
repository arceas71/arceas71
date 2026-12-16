set -e
adb install TitaniumNoir.apk
adb install fixture.apk
adb shell am start -W -n in.arceas.titaniumnoir/.MainActivity
sleep 20
# tap "All apps" (left half of the bottom bar)
set -- $(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tr x ' ')
adb shell input tap $(($1 / 4)) $(($2 - $2 / 14))
sleep 5
adb exec-out screencap -p > drawer.png
adb shell pidof in.arceas.titaniumnoir
