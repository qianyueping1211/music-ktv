set -eu
mkdir -p shots
python fixture.py > /tmp/fixture.log 2>&1 &
adb shell wm size 1920x1080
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
sleep 5
snap home
key 20
key 20
snap board
key 23
snap detail
key 20
snap down
key 4
snap restored
key 4
snap homeagain
tap 550 800
snap online
key 22
snap artistfocus
key 23
snap artistdetail
key 4
key 4
snap returned
tap 200 800
snap library
key 4
tap 930 800
snap audio
key 4
tap 1280 800
snap singers
key 22
key 23
snap songs
key 4
key 4
tap 500 94
adb shell input text qt
key 66
snap search
