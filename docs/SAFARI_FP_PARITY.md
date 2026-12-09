# Safari fingerprinting parity matrix (Safari26)

Source of truth: WebKit audit `answer.md` (rev cacd76e6 + iOS 27.2.1 24B156 WebCore). Status words:
**exact** = same algorithm ported; **equivalent** = Gecko feature with the same effect, differences named;
**approx** = ported in spirit, known differences named; **omitted** = not built; **n/a** = no such thing on Android.
"Tested" means only what is written in the Test column. Nothing here has been run on a phone yet.

| Safari mechanism | Safari26 status | Where | Test |
|---|---|---|---|
| Canvas pixel noise (hash of salt+RGBA, +-3 / +-1 neighbour bounds, black = alpha only, transparent skipped) | exact (algorithm) | fpnoise/canvasnoise.js | node: deterministic per salt, max change 3, transparent untouched |
| Canvas dirty-rect vs full buffer, write-back | approx: no write-back, whole canvas noised on each export (same result for draw-then-export) | fpnoise/noise.js noisedCopy | none |
| Canvas salt per Page per registrable domain | approx: per browser session per site; site from a short suffix rule, not the PSL | noise.js fnv salt, background.js SECRET | none |
| Canvas exports: toDataURL toBlob getImageData OffscreenCanvas.convertToBlob | equivalent in window scope; worker OffscreenCanvas omitted | noise.js | none |
| WebGL readPixels not noised | exact (left alone) | - | - |
| Known-script solid RGBA image + PNG quirk (taint) | omitted; known fingerprinting scripts are blocked by Gecko instead | Gecko ETP fingerprinting list | - |
| Minimal vs Enhanced (tainted-script) gates | equivalent only for Minimal: noise applies where ATFP applies (Private / All / Strongest) | FpNoiseExt.kt fpNoiseMode | none |
| Offline audio noise N(1,sd) table 1025..2048 cells | approx: table + draw ported; sd from create* factory calls (oscillator, compressor, biquad, delay, wave shaper, IIR), not constructors or the real graph | noise.js startRendering | none |
| AudioBufferSource pending/loop multiplier | omitted | - | - |
| One-time buffer noise | exact (WeakSet) | noise.js done | none |
| Analyser FFT noise sd 0.25 on linear magnitude | approx: native dB converted back to linear then noised and converted | noise.js noisedDb (41a4982) | none |
| AudioWorklet input noise | omitted | - | - |
| outputLatency 512/rate when running else 0 | exact | noise.js | none |
| Screen/window (avail = screen, outer = inner, X/Y 0) | equivalent | Gecko Screen*/Window* targets | box Firefox run: values fixed |
| CPU 4 or 8 | equivalent (protected 4; everyone else tiered 4/8) | NavigatorHWConcurrency(+Tiered) | Gecko source read |
| No speech voices | equivalent | +SpeechSynthesis | none |
| GPU identity fixed | equivalent but different string ("Mozilla", not "Apple GPU") | WebGLRendererConstant/VendorConstant | Gecko source read |
| navigator.languages primary only | NOT effective: GeckoRuntimeSettings.computeAcceptLanguages appends the system locales after the requested one | runtime locales | GeckoView source read |
| PDF plugin list | not checked | - | - |
| Media device IDs salted + permission filtering | equivalent (Gecko per-origin device IDs) | Gecko default | none |
| System-only fonts | equivalent | FontVisibility targets | box: 8/51 -> 4/51 CreepJS fonts |
| Dynamic Type text-scale buckets | n/a (no system text scale exposed; app zoom is the user's choice) | - | - |
| Timers 1 ms floor | equivalent (Gecko default 1 ms) | - | box Firefox run: 1 ms steps |
| No Battery API | equivalent (Gecko default) | - | box Firefox run: not exposed |
| URL / referrer filtering for tracker scripts | approx: query stripping + strict referrer for everyone, not per tainted script | Gecko query stripping | none |
| localStorage / cookie cap / form values for tracker scripts | omitted (needs engine taint tracking) | - | - |
| Apple Pay | n/a | - | - |

Full native implementation design (5 packages, 28 acceptance cases) by a peer session:
`agent-work/Codex/2026-10-29-read-this-chat-gpt-ses-https/docs/SAFARI_FP_IMPLEMENTATION_DESIGN.md`
(sha256 e2228d8e...). Package A (existing owners) is next; B-E need engine-level work.
