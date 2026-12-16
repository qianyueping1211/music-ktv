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
snap coldhome
fresh
snap home
key 20
snap category
key 20
snap board
key 23
snap detail
key 20
snap down
key 4
snap restored
key 22
key 23
snap detail2
key 4
snap restored2
key 4
snap homeagain
fresh
key 20
key 22
key 23
snap online
key 22
snap artistfocus
key 23
snap artistdetail
key 20
snap artistdown
key 4
snap artistreturn
key 4
snap returned
fresh
key 20
key 23
snap library
key 4
key 20
key 22
key 22
key 23
snap audio
fresh
key 20
key 22
key 22
key 22
key 23
snap singers
key 22
key 23
snap songs
key 4
snap singerreturn
fresh
key 19
adb shell input text qt
snap typed
key 66
snap search
key 22
key 23
snap searchonline
key 22
key 23
snap searchaudio
fresh
key 23
sleep 3
snap stage
key 23
snap controls
key 4
key 4
snap playinghome
key 23
snap stageagain
adb shell wm size 640x1080
fresh
snap compact
