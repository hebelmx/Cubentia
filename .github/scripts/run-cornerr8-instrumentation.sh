#!/usr/bin/env bash
# GH #500 release gate: LiteRtStickerCenterDetectorDeviceTest against the R8-shrunk cornerR8 build on one emulator.
# The parity case compares against the 3 tuning stills, pushed as the lossless PNG of the RGB bytes Pillow decodes
# (docs/evidence/10-31/litert-v2-int8-benchmark.md section 4). Without them it skips on an emulator, so any skipped or
# missing case fails here.
# Usage: run-cornerr8-instrumentation.sh <serial>
# PYTHON selects the interpreter. It runs with -I, which hides user site-packages, so Pillow must be installed outside
# them: use a venv with the pin from .github/workflows/release.yml.
set -euo pipefail
serial="${1:?usage: run-cornerr8-instrumentation.sh <serial>}"
root="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$root"
adb="${ADB:-${ANDROID_HOME:+$ANDROID_HOME/platform-tools/adb}}"
adb="${adb:-$(command -v adb)}"
python="${PYTHON:-python3}"

test_class=dev.cubentia.app.camera.LiteRtStickerCenterDetectorDeviceTest
test_source="app/src/androidTestDebug/kotlin/${test_class//.//}.kt"
device_dir=/data/local/tmp/cubentia-10-31-tuning
stills=(
  lenovo-tb128xu_stka_bar-warm/corner-1
  lenovo-tb128xu_stlb_bar-warm/corner-1
  sm-s721u1_stla_bar-cool-2/corner-2
)
png_dir=app/build/cornerr8-tuning-stills
results=app/build/outputs/androidTest-results/connected/cornerR8

rm -rf "$png_dir" "$results"
mkdir -p "$png_dir"
"$adb" -s "$serial" shell mkdir -p "$device_dir"
for still in "${stills[@]}"; do
  png="$png_dir/${still//\//_}.png"
  "$python" -I -c "import sys; from PIL import Image; Image.open(sys.argv[1]).convert('RGB').save(sys.argv[2])" \
    "Fixtures/corner/$still.jpg" "$png"
  "$adb" -s "$serial" push "$png" "$device_dir/"
done

status=0
ANDROID_SERIAL="$serial" ./gradlew -Pcubentia.cornerR8=true :app:connectedCornerR8AndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.class=$test_class" || status=$?

# A green Gradle task is not enough: a skipped case passes it. Every @Test the class declares must have run.
declared="$(grep -cE '^[[:space:]]*@Test([^A-Za-z]|$)' "$test_source" || true)"
"$python" -I - "$results" "$test_class" "$declared" <<'PY'
import pathlib
import sys
import xml.etree.ElementTree as ET

results, test_class, declared = pathlib.Path(sys.argv[1]), sys.argv[2], int(sys.argv[3])
executed, problems = set(), []
for report in sorted(results.rglob("TEST-*.xml")):
    for case in ET.parse(report).getroot().iter("testcase"):
        if case.get("classname") != test_class:
            continue
        name = case.get("name")
        outcome = next((tag for tag in ("failure", "error", "skipped") if case.find(tag) is not None), "passed")
        print(f"{outcome:8} {name} ({case.get('time')} s)")
        if outcome == "passed":
            executed.add(name)
        else:
            problems.append(f"{name}: {outcome}")
if declared == 0 or len(executed) < declared:
    problems.append(f"{len(executed)} cases passed but {test_class} declares {declared}")
for problem in problems:
    print(f"::error::cornerR8 instrumentation: {problem}", file=sys.stderr)
if problems:
    sys.exit(1)
print(f"cornerR8 sticker-detector instrumentation: {len(executed)}/{declared} cases passed, none skipped")
PY
exit "$status"
