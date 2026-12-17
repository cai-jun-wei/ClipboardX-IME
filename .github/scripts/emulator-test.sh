#!/usr/bin/env bash
# Smoke test for ClipboardX + ClipboardX-IME on an emulator. Every step logs PASS/FAIL to out/summary.txt
# and keeps going; evidence (screenshots, UI dumps, logcat) goes to out/.
set -u
OUT=out; mkdir -p $OUT
APP=com.clipboardx.sync
IME_PKG=com.cai.clipboardx.ime
IME_ID=$IME_PKG/com.kingzcheung.xime.service.XimeInputMethodService
PERM=com.clipboardx.permission.IME_BRIDGE
APP_APK=$(ls apks/clipboardx-android.apk); IME_APK=$(ls apks/ClipboardX-IME-*.apk | head -1)
log() { echo "[$(date +%T)] $*" | tee -a $OUT/summary.txt; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; log "screenshot $1.png"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1; }
# tap_text NAME text1 [text2 ...]: tap the first UI node whose text or content-desc contains one of the texts.
tap_text() {
  local name=$1; shift
  dump "ui-$name"
  local xy
  xy=$(python3 - "$OUT/ui-$name.xml" "$@" <<'PY'
import sys, re, xml.etree.ElementTree as ET
try: root = ET.parse(sys.argv[1]).getroot()
except Exception: sys.exit(0)
for want in sys.argv[2:]:
    for n in root.iter('node'):
        t = (n.get('text') or '') + '|' + (n.get('content-desc') or '')
        if want in t:
            x1,y1,x2,y2 = map(int, re.findall(r'\d+', n.get('bounds')))
            print((x1+x2)//2, (y1+y2)//2); sys.exit(0)
PY
)
  if [ -n "$xy" ]; then adb shell input tap $xy; log "tap '$*' at $xy"; return 0; fi
  log "tap '$*': not found"; return 1
}
ui_has() { dump "check-$1"; shift; for t in "$@"; do grep -q -- "$t" "$OUT/check-"*.xml 2>/dev/null && return 0; done; return 1; }
wait_boot() { for i in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && adb shell pm path android >/dev/null 2>&1 && return 0; sleep 2; done; return 1; }

log "device: $(adb shell getprop ro.product.cpu.abilist | tr -d '\r'), sdk $(adb shell getprop ro.build.version.sdk | tr -d '\r'), native bridge: $(adb shell getprop ro.dalvik.vm.native.bridge | tr -d '\r')"

# Chinese UI, so the screenshots match what the user sees.
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell "setprop persist.sys.locale zh-Hans-CN; setprop ctl.restart zygote"; sleep 10; adb wait-for-device; wait_boot
log "locale: $(adb shell getprop persist.sys.locale | tr -d '\r')"
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0; adb shell settings put global animator_duration_scale 0
adb shell input keyevent 82; adb shell svc power stayon true
adb logcat -c; adb logcat -v threadtime > $OUT/logcat-full.txt 2>&1 &
LOGCAT_PID=$!

# ---- Step 1: install ----
log "== STEP 1 install"
adb install -r -g "$APP_APK" > $OUT/install-app.txt 2>&1; cat $OUT/install-app.txt | tee -a $OUT/summary.txt
adb install -r -g "$IME_APK" > $OUT/install-ime.txt 2>&1; cat $OUT/install-ime.txt | tee -a $OUT/summary.txt
adb shell dumpsys package $IME_PKG > $OUT/dumpsys-ime.txt
adb shell dumpsys package $APP > $OUT/dumpsys-app.txt
grep -E "primaryCpuAbi|versionName|$PERM" $OUT/dumpsys-ime.txt | tee -a $OUT/summary.txt
if grep -q "$PERM: granted=true" $OUT/dumpsys-ime.txt; then log "STEP1 PASS: IME holds $PERM"; else log "STEP1 FAIL: permission not granted"; fi
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS 2>/dev/null

# ---- Step 2: default IME, launch ClipboardX ----
log "== STEP 2 ime enable/set"
adb shell ime enable $IME_ID | tee -a $OUT/summary.txt
adb shell ime set $IME_ID | tee -a $OUT/summary.txt
log "default_input_method=$(adb shell settings get secure default_input_method | tr -d '\r')"
adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
shot 02-clipboardx-first-launch; dump 02-clipboardx-first-launch
adb shell pidof $APP >/dev/null && log "STEP2: ClipboardX running" || log "STEP2: ClipboardX NOT running"

# ---- Step 3: open a text field, show keyboard ----
log "== STEP 3 keyboard"
adb shell am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact -e name "ClipboardX emulator test 42" >/dev/null 2>&1; sleep 6
shot 03a-contact-editor; dump 03a-contact-editor
tap_text name-field "ClipboardX emulator test 42" || tap_text name-field2 "姓名" "Name" "名字"
sleep 8
shot 03-keyboard-shown; dump 03-keyboard-shown
adb shell dumpsys input_method | grep -E "mInputShown|mCurMethodId|mShowRequested|mInputShown" | tee -a $OUT/summary.txt
adb shell pidof $IME_PKG >/dev/null && log "IME process running (pid $(adb shell pidof $IME_PKG | tr -d '\r'))" || log "IME process NOT running"
sleep 10; shot 03b-keyboard-after-20s

# ---- Step 4: ClipboardX settings → 多端同步 ----
log "== STEP 4 ClipboardX settings sync"
adb shell am start -n $APP/.MainActivity >/dev/null 2>&1; sleep 4
shot 04a-clipboardx-home
tap_text settings "设置" "Settings" && sleep 3
shot 04b-settings
tap_text sync "多端同步" "Sync" && sleep 3
shot 04c-sync
for i in 1 2 3 4 5 6; do
  if ui_has sync "输入法桥接" "Keyboard bridge"; then break; fi
  adb shell input swipe 540 1700 540 600 300; sleep 1
done
shot 04-sync-ime-status; dump 04-sync-ime-status
python3 - "$OUT/04-sync-ime-status.xml" <<'PY' | tee -a $OUT/summary.txt
import sys, xml.etree.ElementTree as ET
try:
    for n in ET.parse(sys.argv[1]).getroot().iter('node'):
        t = n.get('text') or ''
        if '输入法桥接' in t or 'Keyboard bridge' in t: print('STATUS LINE:', t)
except Exception as e: print('no dump', e)
PY

# ---- Step 5: copy text locally, check ClipboardX history and IME panel ----
log "== STEP 5 clipboard"
adb shell am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact -e name "CXCOPY 7781 from emulator" >/dev/null 2>&1; sleep 5
tap_text copy-field "CXCOPY 7781" ; sleep 4
adb shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_A 2>>$OUT/summary.txt; sleep 1
adb shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_C 2>>$OUT/summary.txt; sleep 2
shot 05a-after-ctrl-c
COPIED=0
adb shell dumpsys clipboard > $OUT/dumpsys-clipboard.txt 2>&1
if ! grep -aq "CXCOPY" $OUT/dumpsys-clipboard.txt; then
  # Fallback: long press the field and use the selection toolbar.
  dump 05-field; 
  XY=$(python3 - "$OUT/05-field.xml" <<'PY'
import sys, re, xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).getroot().iter('node'):
    if 'CXCOPY' in (n.get('text') or ''):
        x1,y1,x2,y2 = map(int, re.findall(r'\d+', n.get('bounds'))); print((x1+x2)//2, (y1+y2)//2); break
PY
)
  [ -n "$XY" ] && adb shell input swipe $XY $XY 1200; sleep 2
  shot 05b-longpress
  tap_text selectall "全选" "Select all"; sleep 1
  tap_text copy "复制" "Copy"; sleep 2
  shot 05c-after-copy
fi
adb shell dumpsys clipboard > $OUT/dumpsys-clipboard.txt 2>&1
sleep 5
# The DB is the ground truth for ClipboardX's history (root on google_apis images).
adb shell "ls /data/data/$APP/databases/" | tee -a $OUT/summary.txt
for db in $(adb shell "ls /data/data/$APP/databases/ | grep -v -e '-wal' -e '-shm' -e journal" | tr -d '\r'); do
  adb shell "sqlite3 /data/data/$APP/databases/$db '.tables'" 2>&1 | tee -a $OUT/summary.txt
  adb shell "sqlite3 /data/data/$APP/databases/$db \"select * from sqlite_master where type='table'\"" > $OUT/db-schema-$db.txt 2>&1
  adb shell "sqlite3 /data/data/$APP/databases/$db \"select id, kind, source_app_id, source_app_name, substr(preview_text,1,60), updated_at from clip_items order by updated_at desc limit 10\"" 2>&1 | tee -a $OUT/summary.txt
done
adb shell am start -n $APP/.MainActivity >/dev/null 2>&1; sleep 2
adb shell input keyevent KEYCODE_BACK; adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell am start -n $APP/.MainActivity >/dev/null 2>&1; sleep 4
shot 05d-clipboardx-history; dump 05d-clipboardx-history
grep -q "CXCOPY" $OUT/05d-clipboardx-history.xml && log "STEP5 history: CXCOPY visible in ClipboardX" || log "STEP5 history: CXCOPY NOT visible in ClipboardX UI"
# IME clipboard panel: open the keyboard again and look for a clipboard key.
adb shell am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact >/dev/null 2>&1; sleep 5
tap_text field3 "姓名" "Name" "名字"; sleep 5
shot 05e-keyboard-again; dump 05e-keyboard-again
tap_text clipkey "剪贴板" "Clipboard" "clipboard" && sleep 3
shot 05f-ime-clipboard-panel; dump 05f-ime-clipboard-panel
grep -q "ClipboardX" $OUT/05f-ime-clipboard-panel.xml && log "STEP5 IME panel: 'ClipboardX' text present" || log "STEP5 IME panel: 'ClipboardX' text not in UI dump (keyboard view may not expose a11y nodes; see screenshot)"

# ---- Step 6: logs ----
log "== STEP 6 logs"
sleep 2; kill $LOGCAT_PID 2>/dev/null
grep -aE "FATAL EXCEPTION|UnsatisfiedLinkError|AndroidRuntime|ClipboardXBridge|ImeBridge|libc.*Fatal|DEBUG +: |native_bridge|NativeBridge|$APP|$IME_PKG" $OUT/logcat-full.txt > $OUT/logcat-filtered.txt
APP_PID=$(adb shell pidof $APP | tr -d '\r'); IME_PID=$(adb shell pidof $IME_PKG | tr -d '\r')
log "pids app=$APP_PID ime=$IME_PID"
grep -aE "FATAL EXCEPTION|UnsatisfiedLinkError|Fatal signal" $OUT/logcat-full.txt | tee -a $OUT/summary.txt || log "no FATAL/UnsatisfiedLinkError/Fatal signal in logcat"
adb shell dumpsys input_method > $OUT/dumpsys-input-method.txt
log "done"
exit 0
