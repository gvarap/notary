#!/bin/bash
# Runs on the emulator: update check from 1.0.1, then the walkthrough in several setups.
set -x
OUT="$PWD/qa-out"; mkdir -p "$OUT"
PKG=app.vara.debug
TEST=app.vara.debug.test/androidx.test.runner.AndroidJUnitRunner

shot() { timeout 30 adb exec-out screencap -p > "$OUT/$1.png"; }
dump() { timeout 60 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; timeout 30 adb shell cat /sdcard/ui.xml; }
tap_text() { # taps the first node whose text is exactly $1
  local xy
  xy=$(dump | python3 -c "
import re,sys
x=sys.stdin.read()
for m in re.finditer(r'<node [^>]*>', x):
    n=m.group(0)
    if 'text=\"$1\"' in n or 'content-desc=\"$1\"' in n:
        b=list(map(int,re.findall(r'\d+',re.search(r'bounds=\"([^\"]+)\"',n).group(1))))
        print((b[0]+b[2])//2,(b[1]+b[3])//2); break")
  [ -n "$xy" ] && adb shell input tap $xy
}
wait_for() { # waits up to 25 seconds for text on screen
  for i in $(seq 1 10); do dump | grep -q "$1" && return 0; sleep 2; done; return 1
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
  timeout 900 adb shell am instrument -w -r -e qaPrefix "$name" "$@" -e class app.vara.qa.Walkthrough $TEST > "$OUT/$name-instrument.txt" 2>&1
  mkdir -p "$OUT/$name"
  timeout 120 adb pull /sdcard/Android/data/$PKG/files/qa/. "$OUT/$name/" || true
  adb shell rm -rf /sdcard/Android/data/$PKG/files/qa
  adb logcat -d -b crash > "$OUT/$name-crash.txt" || true
  adb logcat -d -v time | grep -E "app\.vara|AndroidRuntime|NotaryQA|ActivityTaskManager|InputDispatcher|DEBUG" | tail -4000 > "$OUT/$name-logcat.txt" || true
  adb logcat -c || true
}

adb shell settings put global window_animation_scale 1
adb shell input keyevent 82
adb logcat -c

# 1. Update from 1.0.1 with data in it
timeout 300 adb install -r old-1.0.1.apk; grant
adb shell am start -n $PKG/app.vara.ui.MainActivity; sleep 6; shot upgrade-1-open-1.0.1
dump > "$OUT/ui-1.0.1-diary.xml"
tap_text "Write an entry"; sleep 1; shot upgrade-1b-after-tap-1s; sleep 2
adb shell input text "Update%scheck%swritten%sin%sthe%sold%sversion"; sleep 2
shot upgrade-2-typing-in-1.0.1
tap_text Save; sleep 3
adb shell input keyevent 4; sleep 1
shot upgrade-3-saved-in-1.0.1
adb shell am force-stop $PKG
timeout 300 adb install -r app-debug.apk 2>&1 | tee "$OUT/upgrade-install.txt"
adb shell am start -n $PKG/app.vara.ui.MainActivity; sleep 6; shot upgrade-4-after-update
if wait_for "Update check written in the old version"; then echo "kept" > "$OUT/upgrade-result.txt"; else echo "MISSING" > "$OUT/upgrade-result.txt"; fi
adb shell dumpsys package $PKG | grep -E "versionName|versionCode" >> "$OUT/upgrade-result.txt"


# 1b. The app is closed by Android in the middle of writing
tap_text "New entry"; sleep 3
adb shell input text "Unsaved%sdraft%skept%safter%sthe%sapp%swas%sclosed"; sleep 2
shot draft-1-typing
adb shell am force-stop $PKG
adb shell am start -n $PKG/app.vara.ui.MainActivity; sleep 6; shot draft-2-after-reopen
if wait_for "Unsaved draft kept after the app was closed"; then echo "draft kept" >> "$OUT/upgrade-result.txt"; else echo "draft MISSING" >> "$OUT/upgrade-result.txt"; fi

adb logcat -d -v time | grep -E "app\.vara|AndroidRuntime|ActivityTaskManager|InputDispatcher|DEBUG" | tail -3000 > "$OUT/upgrade-logcat.txt" || true
dump > "$OUT/last-ui.xml" || true
adb logcat -c || true
timeout 300 adb install -r -t app-debug-androidTest.apk

# 2. Backup and restore on the device
adb shell pm clear $PKG; grant
timeout 300 adb shell am instrument -w -r -e qaPrefix data -e class app.vara.qa.OnDeviceData $TEST > "$OUT/data-instrument.txt" 2>&1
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
