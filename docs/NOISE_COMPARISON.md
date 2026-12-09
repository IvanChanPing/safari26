# Canvas and audio noise: Safari (WebKit) vs Firefox (Gecko)

Settings > Advanced > Advanced Tracking and Fingerprinting Protection > **Noise Engine** switches between them.
Read from source: WebKit `html/CanvasNoiseInjection.cpp`, `html/CanvasBase.cpp`, `platform/audio/AudioUtilities.cpp`,
`Modules/webaudio/RealtimeAnalyser.cpp` (rev cacd76e6) and Gecko `nsRFPService.cpp` (`RandomizeElements`,
`GenerateCanvasKeyFromImageData`).

| | Safari (WebKit) | Firefox (Gecko) |
|---|---|---|
| Pixels changed | Every non-transparent pixel read back, except flat neighbourhoods (tight bounds suppress the change) | 20 to 255 random pixels per read |
| Size of change | Same offset on R G B A of -3..+3 (or -1..+1 when neighbours bound it); black pixels change alpha only | One bit flipped (XOR 0x1 or 0x2) in one colour channel; alpha untouched |
| Decided by | Hash of salt + the pixel's own RGBA | Key from session key + the whole image; XorShift128+ picks pixel, channel and bit |
| Key lifetime | Random 64-bit salt per tab ("Page") per site, memory only | One browsing-session key per top-level site |
| Uniform images | Flat neighbourhoods get no change | Skipped when all pixels are identical |
| WebGL | Exported image noised; readPixels untouched | readPixels randomized too |
| Known fingerprint scripts | Get a solid colour image | Blocked by the fingerprinting list |
| Web Audio | Samples x N(1, sd) from a 1025..2048 cell table; FFT x N(1, 0.25); outputLatency 512 / rate | No random noise; standardized maths instead (fdlibm, Mozilla bugs 1358149 / 1816381) plus AudioContext / AudioSampleRate targets |

Safari26's Safari engine runs as a built-in extension (`assets/extensions/fpnoise/`), so it differs from Safari in
these known ways: the canvas salt is per browser session per site (not per tab), the site is found with a short
suffix rule (not the full Public Suffix List), audio node counts are made from create* calls (not the real graph),
workers and AudioWorklet are not covered, and a page can see that the functions were replaced.

Which engine owns which readout is decided in one place, `FingerprintPolicy.kt`; `tools/FingerprintPolicyCheck.kt` checks all
24 combinations of engine, scope, Strongest and normal/private tab (0 failures, 2026-12-09). Safari mode is a page-only
PREVIEW until the native work in the peer design (packages B-E) is done.
