#!/bin/bash
# Runs on the emulator: update check from 1.0.1, then the walkthrough in several setups.
set -x
OUT="$PWD/qa-out"; mkdir -p "$OUT"
PKG=app.vara.debug
TEST=app.vara.debug.test/androidx.test.runner.AndroidJUnitRunner

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
tap_text() { # taps the first node whose text is exactly $1
  local xy
  xy=$(dump | python3 -c "
import re,sys
x=sys.stdin.read()
for m in re.finditer(r'<node [^>]*>', x):
    n=m.group(0)
    if 'text=\"$1\"' in n:
        b=list(map(int,re.findall(r'\d+',re.search(r'bounds=\"([^\"]+)\"',n).group(1))))
        print((b[0]+b[2])//2,(b[1]+b[3])//2); break")
  [ -n "$xy" ] && adb shell input tap $xy
}
grant() {
  adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
  adb shell pm grant $PKG android.permission.RECORD_AUDIO || true
}
reset_device() {
  adb shell wm size reset; adb shell wm density reset
  adb shell settings put system font_scale 1.0; adb shell cmd uimode night no
}
run_walk() { # $1 = name, rest = extra args
  local name=$1; shift
  adb shell pm clear $PKG; grant
  adb shell am instrument -w -r -e qaPrefix "$name" "$@" -e class app.vara.qa.Walkthrough $TEST > "$OUT/$name-instrument.txt" 2>&1
  mkdir -p "$OUT/$name"
  adb pull /sdcard/Android/data/$PKG/files/qa/. "$OUT/$name/" || true
  adb shell rm -rf /sdcard/Android/data/$PKG/files/qa
  adb logcat -d -b crash > "$OUT/$name-crash.txt" || true
  adb logcat -c || true
}

adb shell settings put global window_animation_scale 1
adb shell input keyevent 82
adb logcat -c

# 1. Update from 1.0.1 with data in it
adb install -r old-1.0.1.apk; grant
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "Update check: written in version 1.0.1" -n $PKG/app.vara.share.ShareActivity
sleep 6; shot upgrade-1-share-in-1.0.1
tap_text Save; sleep 3
adb shell am start -n $PKG/app.vara.ui.MainActivity; sleep 5; shot upgrade-2-diary-in-1.0.1
adb shell am force-stop $PKG
adb install -r app-debug.apk 2>&1 | tee "$OUT/upgrade-install.txt"
adb shell am start -n $PKG/app.vara.ui.MainActivity; sleep 6; shot upgrade-3-after-update
if dump | grep -q "Update check: written in version 1.0.1"; then echo "kept" > "$OUT/upgrade-result.txt"; else echo "MISSING" > "$OUT/upgrade-result.txt"; fi
adb shell dumpsys package $PKG | grep -E "versionName|versionCode" >> "$OUT/upgrade-result.txt"

adb install -r -t app-debug-androidTest.apk

# 2. Backup and restore on the device
adb shell pm clear $PKG; grant
adb shell am instrument -w -r -e qaPrefix data -e class app.vara.qa.OnDeviceData $TEST > "$OUT/data-instrument.txt" 2>&1
mkdir -p "$OUT/data"; adb pull /sdcard/Android/data/$PKG/files/qa/. "$OUT/data/" || true

# 3. Walkthrough: normal phone, light
run_walk normal
# 4. Narrow screen (320 dp), largest text, dark
adb shell wm size 720x1440; adb shell wm density 360
adb shell settings put system font_scale 2.0; adb shell cmd uimode night yes; sleep 3
run_walk narrow
reset_device; sleep 2
# 5. Compact mode, normal phone
run_walk compact -e compact true

adb logcat -d -b crash > "$OUT/all-crash.txt" || true
ls -R "$OUT" | head -300
exit 0
