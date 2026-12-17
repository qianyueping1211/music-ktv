set -eu
mkdir -p shots
python fixture.py > /tmp/fixture.log 2>&1 &
adb shell wm size 1080x1920
adb shell wm density 320
adb shell settings put system accelerometer_rotation 0
adb shell settings put secure show_ime_with_hard_keyboard 0
adb install -r android-tv/app/build/outputs/apk/debug/*.apk
adb shell input keyevent 82
adb shell am start -W -n com.musicktv.tv/.MainActivity
trap 'adb logcat -d AndroidRuntime:E ActivityManager:E "*:S" >shots/errors.txt' EXIT
function snap() { sleep 1; adb exec-out screencap -p > "shots/$1.png"; echo "$1"; }
function key() { adb shell input keyevent "$@"; sleep .55; }
function tap() { adb shell input tap "$1" "$2"; sleep .6; }
function fresh() {
 adb shell am force-stop com.musicktv.tv
 adb shell am start -W -n com.musicktv.tv/.MainActivity
 sleep 2
}
adb shell wm size
adb shell wm density
sleep 5
function singers() {
 key 20
 key 22
 key 22
 key 22
 key 23
}
singers
snap singers
key 4
snap directhome
singers
key 22
key 23
snap songs
key 4
snap restored
key 4
snap home
