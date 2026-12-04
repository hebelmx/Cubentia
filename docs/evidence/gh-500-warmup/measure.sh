#!/usr/bin/env bash
# usage: measure.sh <serial> <prefix> [busy]   (prefix: lenovo | s24fe | s24fe-busy)
# busy: one endless "yes" per CPU runs on the device for the whole set (bounded by timeout), then is killed.
set -u
cd "$(git -C "$(dirname "$0")" rev-parse --show-toplevel)" || exit 1
export ANDROID_HOME=$HOME/Android/Sdk JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64
ADB=$ANDROID_HOME/platform-tools/adb
SIGNER=$(ls -d $ANDROID_HOME/build-tools/*/apksigner | sort -V | tail -1)
S=$1; P=$2; MODE=${3:-quiet}
PKG=com.exxerpro.cubentia
ACT=$PKG/dev.cubentia.app.solver.MethodSolveBenchmarkActivity
APK=app/build/outputs/apk/benchmark/app-benchmark.apk
OUT=build/gh500/$P; BK=build/gh500/apk-backup/$P
mkdir -p $OUT $BK
RAW=$OUT/$P-raw.log; COND=$OUT/$P-conditions.txt
a() { $ADB -s $S "$@" </dev/null; }
focus() { a shell dumpsys window | grep -m1 mCurrentFocus | tr -d '\r'; }
# 0 only if awake, not locked, and the foreground is a launcher or the harness
free() {
  local f l w
  for _ in 1 2 3 4 5 6; do
    l=$(a shell dumpsys trust | grep -m1 -o 'deviceLocked=[0-9]')
    w=$(a shell dumpsys power | grep -m1 -o 'mWakefulness=[A-Za-z]*')
    f=$(focus)
    [ "$l" = deviceLocked=0 ] && [ "$w" = mWakefulness=Awake ] || { echo "NOT FREE: $l $w $f"; return 1; }
    case "$f" in *[Ll]auncher*|*MethodSolveBenchmarkActivity*) return 0;; esac
    sleep 2
  done
  echo "NOT FREE: foreground $f"; return 1
}
snapshot() {
  { echo "## $1"; date; a shell dumpsys battery | grep -E '^  (AC powered|USB powered|Wireless powered|status|level|temperature):'
    a shell dumpsys thermalservice | grep -m1 'Thermal Status'
    echo "low_power: $(a shell settings get global low_power)"
    a shell cat /proc/meminfo | grep -E '^(MemTotal|MemFree|MemAvailable|SwapTotal|SwapFree):'
    a shell cat /proc/loadavg; } | tr -d '\r' >> $COND
}
status() { a shell dumpsys package $PKG | grep -E 'flags=\[|lastUpdateTime|\[status=' | tr -d '\r'; }

free || exit 2
paths=$(a shell pm path $PKG | tr -d '\r' | sed 's/^package://')
[ "$(echo "$paths" | wc -l)" = 1 ] && [ -n "$paths" ] || { echo "STOP: unexpected apk set: $paths"; exit 3; }
if [ ! -f $BK/base.apk ]; then a pull "$paths" $BK/base.apk >/dev/null || exit 3; fi
want=$(a shell sha256sum "$paths" | awk '{print $1}'); have=$(sha256sum $BK/base.apk | awk '{print $1}')
[ "$want" = "$have" ] || { echo "STOP: backup differs from the installed apk"; exit 3; }
cert() { $SIGNER verify --print-certs "$1" 2>/dev/null | grep -m1 'SHA-256 digest' | awk '{print $NF}'; }
c1=$(cert $BK/base.apk); c2=$(cert $APK)
echo "installed cert $c1 / benchmark cert $c2"
[ -n "$c1" ] && [ "$c1" = "$c2" ] || { echo "STOP: signer differs, install -r would be refused"; exit 4; }
{ echo "## original install"; echo "sha256 $have"; status; echo "## benchmark apk"; sha256sum $APK; } >> $COND
: > $RAW
free || exit 2
restore() {
  [ $MODE = busy ] && { a shell pkill -x yes; echo "load stopped, yes left: $(a shell pgrep -x yes | wc -l)"; }
  echo "restoring original apk"
  a install -r $BK/base.apk || echo "RESTORE FAILED: $BK/base.apk"
  a shell am force-stop $PKG
  p=$(a shell pm path $PKG | tr -d '\r' | sed 's/^package://')
  r=$(a shell sha256sum "$p" | awk '{print $1}')
  { echo "## restored install"; echo "sha256 $r"; status; } >> $COND
  [ "$r" = "$have" ] && echo "RESTORED $r" || echo "RESTORE MISMATCH $r != $have"
}
a install -r $APK || { echo "STOP: install -r refused"; exit 5; }
trap restore EXIT
{ echo "## benchmark install"; status; } >> $COND
if [ $MODE = busy ]; then
  n=$(a shell nproc | tr -d '\r')
  a shell "for i in \$(seq $n); do nohup timeout 1500 yes >/dev/null 2>&1 & done"
  sleep 60
  echo "load: $(a shell pgrep -x yes | wc -l) yes processes" | tee -a $COND
fi
snapshot "before $P"
run=0
for index in $(seq 0 10 240); do
  for kind in BEGINNER TWO_LOOK FULL_OLL_PLL; do
    if [ $(( index / 10 % 2 )) = 0 ]; then arms="join nojoin"; else arms="nojoin join"; fi
    for arm in $arms; do
      free || { echo "STOPPED at index $index $kind $arm"; snapshot "stopped $P"; exit 6; }
      extra=""; [ $arm = nojoin ] && extra="--ez joinWarmUp false"
      a shell am force-stop $PKG
      a logcat -c
      echo "## run $run arm=$arm kind=$kind index=$index" >> $RAW
      a shell am start -W --activity-multiple-task -n $ACT --es kind $kind --es mode cold --ei index $index --ei count 3 $extra >/dev/null || { echo "STOP: am start failed"; exit 7; }
      ok=0
      for _ in $(seq 1 90); do
        log=$(a logcat -d -v epoch -s 'MethodSolveBenchmark:*' | tr -d '\r')
        if echo "$log" | grep -qE 'MethodSolveBenchmark: done$'; then ok=1; break; fi
        echo "$log" | grep -q measurement-incomplete && break
        sleep 0.5
      done
      echo "$log" | grep -v '^---------' >> $RAW
      [ $ok = 1 ] || { echo "STOP: no done for run $run"; exit 8; }
      run=$((run+1))
    done
    [ $(( index % 50 )) = 0 ] && echo "## loadavg index $index $kind: $(a shell cat /proc/loadavg | tr -d '\r')" >> $COND
  done
  echo "index $index done ($run runs)"
done
snapshot "after $P"
a shell am force-stop $PKG
echo COMPLETE $run
