#!/usr/bin/env python3
"""Purpose: retain pinned Mozilla WPT encrypted-playback fixtures for real UI tests.
Invocation: parity workflow, before runner HTTP server. Contract: vendor scripts,
ClearKey handler and encrypted AAC/H264 bytes stay intact. Only the vendor page
gets muted controls and a visible result adapter; no replacement DRM algorithm.
Verification: binary hashes/header checks, source hashes and generated JS parse;
actual CDM/decode/compositor behavior is tested only on the CI ARM64 Android UI.
"""
import hashlib
import json
from pathlib import Path
import urllib.request


REVISION = "28eab01ab96ba4885f9f693a946bf027b7d15658"
BASE = f"https://raw.githubusercontent.com/mozilla-firefox/firefox/{REVISION}/testing/web-platform/tests/"
FILES = [
    "resources/testharness.js", "resources/testharnessreport.js",
    "encrypted-media/util/utils.js", "encrypted-media/util/testmediasource.js",
    "encrypted-media/util/utf8.js", "encrypted-media/util/clearkey-messagehandler.js",
    "encrypted-media/content/content-metadata.js", "encrypted-media/scripts/playback-temporary.js",
    "encrypted-media/clearkey-mp4-playback-temporary.https.html",
    "encrypted-media/content/audio_aac-lc_128k_dashinit.mp4",
    "encrypted-media/content/video_512x288_h264-360k_enc_dashinit.mp4",
]
MEDIA_HASHES = {
    "audio_aac-lc_128k_dashinit.mp4": "95fcd7be6f5a291f511db95926d1086b2dea93f8988f10d80d4578c77a5d085d",
    "video_512x288_h264-360k_enc_dashinit.mp4": "05702a904f0e4f5eb1cac2ee37b9c038d7a58df90e11c484c4658072b39fa362",
}
ADAPTER = """
// Purpose: adapt the upstream WPT result to actual Android UI evidence.
// Contract: preserve vendor CDM/key/media operations; observe frames and completion.
// Visual: visible status and JSON above the vendor test/video output.
config.video.muted = true;
config.video.controls = true;
setup({explicit_timeout: true, timeout_multiplier: 4});
const query = new URLSearchParams(location.search);
let presentedFrames = 0;
const frameCallbacksAvailable = typeof config.video.requestVideoFrameCallback === "function";
if (frameCallbacksAvailable) {
  const frame = () => { presentedFrames++; config.video.requestVideoFrameCallback(frame); };
  config.video.requestVideoFrameCallback(frame);
}
add_completion_callback((tests, harness) => {
  const result = {
    engine: query.get("engine"), sample: query.get("sample"), mode: "eme",
    secureContext: isSecureContext, harnessStatus: harness.status,
    tests: tests.map(t => ({name: t.name, status: t.status, message: t.message})),
    time: config.video.currentTime, width: config.video.videoWidth, height: config.video.videoHeight,
    presentedFrames, frameCallbacksAvailable
  };
  document.getElementById("parity-result").textContent = "PARITY_RESULT " + JSON.stringify(result);
  document.getElementById("parity-status").textContent = "PARITY EME COMPLETE";
});
runTest(config);
"""


def prepare(site, evidence):
    """Fetch exact revision resources, validate media and retain original source.
    Invocation: main. Contract: bounded downloads, unique page adapter anchor,
    every vendor byte hashed before modification. Verification: readbacks/CI.
    """
    records = {}
    for name in FILES:
        with urllib.request.urlopen(BASE + name, timeout=90) as response:
            data = response.read(10 * 1024 * 1024 + 1)
        assert len(data) <= 10 * 1024 * 1024, name
        digest = hashlib.sha256(data).hexdigest()
        if name.endswith(".mp4"):
            assert b"ftyp" in data[:128] and digest == MEDIA_HASHES[Path(name).name], name
        path = site / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        assert path.read_bytes() == data
        records[name] = {"sha256": digest, "bytes": len(data)}
    original = site / "encrypted-media/clearkey-mp4-playback-temporary.https.html"
    html = original.read_text()
    assert html.count("runTest(config);") == 1 and html.count("<body>") == 1 and html.count("<head>") == 1
    html = html.replace("<head>", '<head><meta name="viewport" content="width=device-width, initial-scale=1">', 1)
    html = html.replace("<body>", '<body><h1>Encrypted media checks</h1><p id="parity-status">RUNNING</p><pre id="parity-result" style="white-space:pre-wrap;overflow-wrap:anywhere"></pre>', 1)
    html = html.replace("runTest(config);", ADAPTER, 1)
    (site / "eme.html").write_text(html)
    evidence.mkdir(parents=True, exist_ok=True)
    (evidence / "eme-served.html").write_text(html)
    (evidence / "wpt-fixtures.json").write_text(json.dumps({"revision": REVISION, "sources": records,
        "served_html_sha256": hashlib.sha256(html.encode()).hexdigest()}, indent=2))
    print("Pinned WPT fixture files:", len(records))


if __name__ == "__main__":
    prepare(Path(".github/parity-site"), Path("evidence"))
