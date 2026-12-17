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
SIZE=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); W=${SIZE%x*}; H=${SIZE#*x}; log "screen ${W}x${H}"
swipe_up() { adb shell input swipe $((W/2)) $((H*8/10)) $((W/2)) $((H*3/10)) 400; }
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
STOCK_IME=$(adb shell settings get secure default_input_method | tr -d '\r'); log "stock IME: $STOCK_IME"
log "== STEP 2 ime enable/set"
adb shell ime enable $IME_ID | tee -a $OUT/summary.txt
adb shell ime set $IME_ID | tee -a $OUT/summary.txt
log "default_input_method=$(adb shell settings get secure default_input_method | tr -d '\r')"
adb shell monkey -p $APP -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
shot 02-clipboardx-first-launch; dump 02-clipboardx-first-launch
adb shell pidof $APP >/dev/null && log "STEP2: ClipboardX running" || log "STEP2: ClipboardX NOT running"

# ---- Step 3: open a text field, show keyboard ----
log "== STEP 3 keyboard"
open_field() { # $1 name
  adb shell am start -W -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact >/dev/null 2>&1; sleep 8
  tap_text "$1-dlg" "取消" "Cancel" "以后再说" "Skip" && sleep 3   # "add an account" dialog
  tap_text "$1" "名字" "姓名" "First name" "Name" || { sleep 5; tap_text "$1-retry" "名字" "姓名" "First name" "Name"; }
}
open_field field3
sleep 8
shot 03-keyboard-shown; dump 03-keyboard-shown
adb shell dumpsys input_method | grep -E "mCurMethodId|mInputShown" | tee -a $OUT/summary.txt
adb shell pidof $IME_PKG >/dev/null && log "IME process running (pid $(adb shell pidof $IME_PKG | tr -d '\r'))" || log "IME process NOT running"
python3 - "$OUT/03-keyboard-shown.xml" <<'PY2' > $OUT/ime-nodes-03.txt
import sys, xml.etree.ElementTree as ET
try:
    for n in ET.parse(sys.argv[1]).getroot().iter('node'):
        if 'clipboardx.ime' in (n.get('package') or ''): print(repr(n.get('text')), repr(n.get('content-desc')), n.get('class'), n.get('bounds'))
except Exception as e: print(e)
PY2
log "IME a11y nodes: $(wc -l < $OUT/ime-nodes-03.txt)"
sleep 10; shot 03b-keyboard-after-20s

# ---- Step 4: ClipboardX settings → 多端同步 ----
log "== STEP 4 ClipboardX settings sync"
adb shell input keyevent KEYCODE_BACK; adb shell input keyevent KEYCODE_BACK
adb shell am start -n $APP/.MainActivity >/dev/null 2>&1; sleep 4
shot 04a-clipboardx-home; dump 04a-home
# The settings gear has no label: tap the right-most clickable node in the top bar.
XY=$(python3 - "$OUT/04a-home.xml" <<'PY2'
import sys, re, xml.etree.ElementTree as ET
best=None
for n in ET.parse(sys.argv[1]).getroot().iter('node'):
    if n.get('clickable')!='true' or 'clipboardx.sync' not in (n.get('package') or ''): continue
    x1,y1,x2,y2 = map(int, re.findall(r'\d+', n.get('bounds')))
    if y1 < 300 and (best is None or x1 > best[0] or (x1 == best[0] and y1 < best[1])): best=(x1,y1,x2,y2)
if best: print((best[0]+best[2])//2, (best[1]+best[3])//2)
PY2
)
log "gear at $XY"; [ -n "$XY" ] && adb shell input tap $XY; sleep 3
shot 04b-settings
tap_text sync "多端同步" "Sync" && sleep 3
shot 04c-sync
for i in 1 2 3 4 5 6 7 8; do
  if ui_has sync$i "输入法桥接" "Keyboard bridge"; then break; fi
  swipe_up; sleep 1
done
shot 04-sync-ime-status; dump 04-sync-ime-status
python3 - "$OUT/04-sync-ime-status.xml" <<'PY2' | tee -a $OUT/summary.txt
import sys, xml.etree.ElementTree as ET
try:
    for n in ET.parse(sys.argv[1]).getroot().iter('node'):
        t = n.get('text') or ''
        if '输入法桥接' in t or 'Keyboard bridge' in t: print('STATUS LINE:', t)
except Exception as e: print('no dump', e)
PY2

# ---- Step 5: copy text locally, check ClipboardX history and IME panel ----
log "== STEP 5 clipboard"
adb shell input keyevent KEYCODE_HOME
# Type the text with the stock keyboard (Rime would compose letters), then switch back to ClipboardX 输入法 and copy.
adb shell ime set "$STOCK_IME" | tee -a $OUT/summary.txt
open_field field5; sleep 3
adb shell input text "CXCOPY7781emu"; sleep 2
adb shell ime set $IME_ID | tee -a $OUT/summary.txt; sleep 4
shot 05a-typed
dump 05-field
XY=$(python3 - "$OUT/05-field.xml" <<'PY2'
import sys, re, xml.etree.ElementTree as ET
for n in ET.parse(sys.argv[1]).getroot().iter('node'):
    if 'CXCOPY' in (n.get('text') or ''):
        x1,y1,x2,y2 = map(int, re.findall(r'\d+', n.get('bounds'))); print((x1+x2)//2, (y1+y2)//2); break
PY2
)
log "field with text at: $XY"
COPY_TIME=$(adb shell date +%s | tr -d '\r')
adb shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_A >/dev/null 2>&1 && adb shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_C >/dev/null 2>&1 && log "sent ctrl+a ctrl+c"
sleep 2
if [ -n "$XY" ]; then
  adb shell input swipe $XY $XY 1500; sleep 2
  shot 05b-longpress
  tap_text selectall "全选" "Select all"; sleep 2
  tap_text copy "复制" "Copy"; sleep 2
fi
shot 05c-after-copy
sleep 6
DB=/data/data/$APP/databases/clipboardx.db
adb shell "sqlite3 $DB \"select id, kind, source_app_id, source_app_name, substr(preview_text,1,60), updated_at from clip_items order by updated_at desc limit 10\"" 2>&1 | tee $OUT/db-clip_items.txt | tee -a $OUT/summary.txt
grep -q CXCOPY $OUT/db-clip_items.txt && log "STEP5 DB: CXCOPY row present in ClipboardX history" || log "STEP5 DB: no CXCOPY row"
adb shell input keyevent KEYCODE_BACK; adb shell input keyevent KEYCODE_BACK
adb shell am start -n $APP/.MainActivity >/dev/null 2>&1; sleep 4
shot 05d-clipboardx-history; dump 05d-clipboardx-history
grep -q "CXCOPY" $OUT/05d-clipboardx-history.xml && log "STEP5 history UI: CXCOPY visible in ClipboardX" || log "STEP5 history UI: CXCOPY NOT visible"
# IME clipboard panel
open_field field5e; sleep 6
shot 05e-keyboard-again; dump 05e-keyboard-again
tap_text clipkey "剪贴板" "剪切板" "Clipboard" "clipboard" && sleep 3
shot 05f-ime-clipboard-panel; dump 05f-ime-clipboard-panel
grep -q "ClipboardX" $OUT/05f-ime-clipboard-panel.xml && log "STEP5 IME panel: 'ClipboardX' text present" || log "STEP5 IME panel: 'ClipboardX' not in UI dump (see screenshot)"

# ---- Step 6: logs ----
log "== STEP 6 logs"
sleep 2; kill $LOGCAT_PID 2>/dev/null
grep -aE "FATAL EXCEPTION|UnsatisfiedLinkError|ndk_translation|houdini|AndroidRuntime|ClipboardXBridge|ImeBridge|libc.*Fatal|DEBUG +: |native_bridge|NativeBridge|$APP|$IME_PKG" $OUT/logcat-full.txt > $OUT/logcat-filtered.txt
APP_PID=$(adb shell pidof $APP | tr -d '\r'); IME_PID=$(adb shell pidof $IME_PKG | tr -d '\r')
log "pids app=$APP_PID ime=$IME_PID"
grep -aE "FATAL EXCEPTION|UnsatisfiedLinkError|Fatal signal" $OUT/logcat-full.txt | tee -a $OUT/summary.txt || log "no FATAL/UnsatisfiedLinkError/Fatal signal in logcat"
adb shell dumpsys input_method > $OUT/dumpsys-input-method.txt
mkdir -p $OUT/tombstones; for t in $(adb shell ls /data/tombstones/ 2>/dev/null | tr -d '\r' | grep tombstone | head -3); do adb pull /data/tombstones/$t $OUT/tombstones/ >/dev/null 2>&1; done
log "tombstones: $(ls $OUT/tombstones | tr '\n' ' ')"
log "done"
exit 0
