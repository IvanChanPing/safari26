#!/usr/bin/env bash
# Purpose: run existing UI coverage plus gesture-driven screen/media and timing probes on both ARM64 engines.
# Invocation: engine-parity.yml after emulator boot. Contract: one emulator, separate app IDs; every sample's raw
# results and UI evidence are uploaded automatically. A suite/media failure makes the job fail, never a release.
# Verification: retained JSON/XML/screenshots, am start -W output, and APK identity receipts.
set -uo pipefail
mkdir -p evidence
python3 -m http.server 8765 --bind 0.0.0.0 --directory .github/parity-site > evidence/http.log 2>&1 &
HTTP=$!
trap 'kill "$HTTP" 2>/dev/null || true' EXIT
adb reverse tcp:8765 tcp:8765
status=0
for engine in stock custom; do
  export SAFARI26_TEST_PACKAGE="com.ivanchanping.safari26.engineparity.$engine"
  export SAFARI26_TEST_APK="$PWD/inputs/engine-parity-$engine/parity-$engine.apk"
  bash .github/scripts/uitest.sh || status=1
  mv uitest "evidence/$engine-uitest"
  mkdir -p uitest "evidence/$engine-probes"
  for sample in 1 2 3 4 5; do
    url="http://127.0.0.1:8765/?engine=$engine&sample=$sample"
    adb shell am force-stop "$SAFARI26_TEST_PACKAGE"
    timeout 90 adb shell am start -W -a android.intent.action.VIEW -d "$url" -p "$SAFARI26_TEST_PACKAGE" > "evidence/$engine-probes/start-$sample.txt" 2>&1 || status=1
    python3 .github/scripts/uidrive.py wait --text "Engine checks $engine $sample" --secs 90 --name "page-$sample" || status=1
    # Real scroll gesture exercises the collapsed-toolbar viewport before reading screen metrics.
    adb shell input swipe 160 520 160 220 500
    python3 .github/scripts/uidrive.py tap --text "Run engine checks" --name "run-$sample" || status=1
    # Media permission questions use the app's intended UI path, never a pref/permission bypass.
    # Wait for the delayed EME question or completion; decoding runs before that question appears.
    python3 .github/scripts/uidrive.py wait --regex 'Allow This Time|PARITY CHECKS COMPLETE' --secs 180 --name "permission-or-result-$sample" || status=1
    python3 .github/scripts/uidrive.py tap --text "Allow This Time" --name "allow-$sample" >/dev/null 2>&1 || true
    python3 .github/scripts/uidrive.py wait --text "PARITY CHECKS COMPLETE" --secs 180 --name "result-$sample" || status=1
    adb exec-out screencap -p > "evidence/$engine-probes/result-$sample.png"
    python3 - "$engine" "$sample" <<'PY' || status=1
import json, pathlib, sys, xml.etree.ElementTree as ET
engine, sample = sys.argv[1:]
paths = list(pathlib.Path('uitest').glob('result-' + sample + '*.xml'))
results = []
for path in paths:
    for node in ET.parse(path).iter('node'):
        value = node.get('text', '')
        if value.startswith('PARITY_RESULT '):
            results.append(json.loads(value.removeprefix('PARITY_RESULT ')))
assert results, 'No page result in actual UI dump'
result = results[-1]
assert result['engine'] == engine and result['sample'] == sample
pathlib.Path('evidence/' + engine + '-probes/result-' + sample + '.json').write_text(json.dumps(result, indent=2))
assert all(result[name]['pass'] for name in ('webm', 'mp4', 'audio', 'canvas', 'dates')), result
if engine == 'custom':
    assert result['screenPass'], result['screens']
PY
  done
  mv uitest "evidence/$engine-probe-ui"
done
# Purpose: compare the same five real app launches/page loads on one ARM64 guest.
# Contract: retain every observation; report medians and ratios without inventing
# a performance win or hiding failed/missing samples. Verification: CI JSON receipt.
python3 - <<'PY' || status=1
import json, pathlib, re, statistics
root = pathlib.Path('evidence')
summary = {}
for engine in ('stock', 'custom'):
    launches, pages = [], []
    for sample in range(1, 6):
        launch = (root / f'{engine}-probes/start-{sample}.txt').read_text()
        value = re.search(r'^TotalTime:\s*(\d+)', launch, re.M)
        assert value, launch
        launches.append(int(value[1]))
        result = json.loads((root / f'{engine}-probes/result-{sample}.json').read_text())
        assert result['navigation'] and result['navigation'][0]['load'] > 0, result
        pages.append(result['navigation'][0]['load'])
    summary[engine] = {'startup_ms': launches, 'page_load_ms': pages,
                       'startup_median_ms': statistics.median(launches),
                       'page_load_median_ms': statistics.median(pages)}
summary['custom_over_stock'] = {key: summary['custom'][key] / summary['stock'][key]
                               for key in ('startup_median_ms', 'page_load_median_ms')}
(root / 'performance.json').write_text(json.dumps(summary, indent=2))
print(json.dumps(summary, indent=2))
PY
exit "$status"
