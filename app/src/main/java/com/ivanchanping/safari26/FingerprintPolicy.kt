package com.ivanchanping.safari26

/**
 * FingerprintPolicy.kt — the ONE place that decides fingerprinting behaviour (package A of the peer design
 * agent-work/Codex/2026-10-29-read-this-chat-gpt-ses-https/docs/SAFARI_FP_IMPLEMENTATION_DESIGN.md §3).
 * Inputs: Settings > Advanced Tracking and Fingerprinting Protection scope (Off / Private Browsing / All Browsing),
 * Noise Engine (Safari / Firefox), the AdGuard Fingerprint Blocker switch (an add-on, Browser.resolveFpPolicy) and
 * Strongest Protection. Output: an immutable ResolvedPolicy that Browser
 * .applyEngineSettings (engine), FpNoiseExt (extension) and Settings (status text) all read, so they cannot disagree.
 *  - Off means the advanced protection is off; Gecko's baseline protection stays on (baselineEnabled is always true).
 *  - Strongest differs per Noise Engine (user 2026-12-10: "advanced protection do different things depending on whether
 *    you have Firefox or Safari"): Firefox = "+AllTargets" (Tor-style: canvas reads get random filler); Safari =
 *    SAFARI_STRONGEST = every target except the filler/prompt ones, so canvas keeps Safari-style small per-site changes and
 *    third-party canvas extraction stays blocked (peer RUN 8/9 "V5", desktop FF146: 0 page errors, per site+session,
 *    frames and workers covered, flat colours untouched).
 *  - AdGuard is an ADD-ON like Block Ads (user 2026-12-10 "optional toggle like the u block"): the engine targets above
 *    stay exactly as they are; AdGuard's page script adds its canvas changes on top and owns page audio, so the Safari
 *    audio extension is off while it runs (one page-script hook per audio API).
 *  - Canvas/WebGL outside Strongest = Gecko CanvasRandomization + WebGLRandomization WITHOUT EfficientCanvasRandomization
 *    (CanvasUtils.cpp checks Efficient first and then only noises encoded images). Box canvas-tests 2026-12-10 (M2): photo
 *    resize max error 2, QR decodes, flat colours untouched; the old Safari-preview canvas threw page errors (M3). So the
 *    extension now does AUDIO only, in both scopes (user 2026-12-10: standard = strongest that breaks no websites).
 *  - Safari audio here is a PREVIEW (page world + same-origin frames, no workers, no native graph); capabilityStatus says so.
 *    Since 2026-12-14 it runs for BOTH engines (user: every value must change on every visit, Firefox too); the engines now
 *    differ only in Strongest's canvas (Firefox filler vs Safari small changes). Gecko's canvas/WebGL key is renewed after
 *    every page load by the fpnoise add-on (background.js rekey -> Services.rfp.cleanAllRandomKeys).
 * Invocation: Browser.resolveFpPolicy -> applyEngineSettings (Gecko targets, FpNoiseExt, UserScripts AdGuard switch).
 * Contract: baseline overrides are always "" (Gecko's own default set); AdGuard never removes engine targets.
 * Verification: tools/FingerprintPolicyCheck.kt covers all 48 engine/AdGuard/scope/Strongest/context combinations
 * (resolver only; not run on the box: no builds there). Phone behaviour of SAFARI_STRONGEST: UNVERIFIED (desktop only).
 */
object FingerprintPolicy {
    enum class Scope { OFF, PRIVATE, ALL }
    enum class Engine { FIREFOX, SAFARI }
    enum class CanvasOwner { GECKO, SAFARI_PREVIEW }
    enum class AudioOwner { SAFARI_PREVIEW, ADGUARD }
    enum class ExtensionMode(val wire: String) { OFF("off"), PRIVATE_AUDIO("private-audio"), ALL_AUDIO("all-audio"),
        PRIVATE_PREVIEW("private-preview"), ALL_PREVIEW("all-preview") }
    enum class Capability { READY, PARTIAL_PREVIEW }

    data class Resolved(val generation: Int, val scope: Scope, val engine: Engine, val strongest: Boolean, val adguard: Boolean,
                        val fullNormal: Boolean, val fullPrivate: Boolean, val baselineEnabled: Boolean,
                        val fullOverrides: String, val baselineOverrides: String,
                        val canvasOwner: CanvasOwner, val audioOwner: AudioOwner, val extensionMode: ExtensionMode,
                        val capability: Capability)

    /** Gecko RFPTargets used for the Safari-equivalent surfaces (every name checked against RFPTargets.inc). */
    val COMMON = listOf("ScreenRect", "ScreenAvailRect", "WindowOuterSize", "WindowScreenXY", "WindowInnerScreenXY",
        "NavigatorHWConcurrency", "AudioContext", "AudioSampleRate", "WebGLRendererConstant",
        "WebGLVendorConstant", "FontVisibilityBaseSystem", "FontVisibilityLangPack")
    /** Safari + Strongest: every Gecko target except the three that replace canvas pictures with filler or a prompt
     *  (GeckoView has no canvas prompt, so the prompt target also yields filler) and the encoded-image-only mode. */
    // -JSDateTimeUTC,-ReduceTimerPrecision (2026-12-14, user: change per visit, not one fixed value): Strongest no longer
    // forces UTC + 16.667 ms timers, so fpnoise's per-visit timezone and timer precision apply (experiment/prefs.js visitObserve)
    // -SpeechSynthesis (2026-12-14): the real voice list stays visible so fpnoise visit.js can return a random subset per visit
    const val SAFARI_STRONGEST = "+AllTargets,-CanvasImageExtractionPrompt,-CanvasExtractionBeforeUserInputIsBlocked,-EfficientCanvasRandomization,-SpeechSynthesis,-JSDateTimeUTC,-ReduceTimerPrecision"

    fun scopeOf(pref: String?) = when (pref) { "All Browsing" -> Scope.ALL; "Off" -> Scope.OFF; else -> Scope.PRIVATE }
    fun engineOf(pref: String?) = when (pref) { "Firefox" -> Engine.FIREFOX; else -> Engine.SAFARI }

    fun resolve(scope: Scope, engine: Engine, strongest: Boolean, generation: Int, adguard: Boolean = false): Resolved {
        val fullNormal = strongest || scope == Scope.ALL
        val fullPrivate = strongest || scope != Scope.OFF
        val canvas = CanvasOwner.GECKO
        // Both engines get the Safari audio noise (user 2026-12-14: every value must change on every visit, Firefox too)
        val audio = if (adguard) AudioOwner.ADGUARD else AudioOwner.SAFARI_PREVIEW
        val ext = when {
            adguard -> ExtensionMode.OFF
            strongest -> ExtensionMode.ALL_AUDIO
            scope == Scope.OFF -> ExtensionMode.OFF
            scope == Scope.PRIVATE -> ExtensionMode.PRIVATE_AUDIO
            else -> ExtensionMode.ALL_AUDIO
        }
        val full = when {
            strongest && engine == Engine.FIREFOX -> "+AllTargets,-SpeechSynthesis,-JSDateTimeUTC,-ReduceTimerPrecision"
            strongest -> SAFARI_STRONGEST
            else -> ((COMMON + "CanvasRandomization" + "WebGLRandomization").map { "+$it" } + "-EfficientCanvasRandomization").joinToString(",")
        }
        // baseline (tabs outside the chosen scope): Gecko's own default set, whatever AdGuard does on top.
        val baseline = ""
        return Resolved(generation, scope, engine, strongest, adguard, fullNormal, fullPrivate, true, full, baseline, canvas, audio, ext,
            // any active Safari preview (canvas or audio-only under Strongest) is page-world only, so never "READY" (review 2026-12-09)
            if (adguard || ext != ExtensionMode.OFF) Capability.PARTIAL_PREVIEW else Capability.READY)
    }

    /** Which noise owners are active for one browsing context (false = normal tab, true = private tab). */
    fun activeIn(p: Resolved, private: Boolean): Pair<String, String> {
        val full = if (private) p.fullPrivate else p.fullNormal
        val extHere = when (p.extensionMode) {
            ExtensionMode.OFF -> false
            ExtensionMode.PRIVATE_AUDIO, ExtensionMode.PRIVATE_PREVIEW -> private
            else -> true
        }
        val extCanvas = extHere && (p.extensionMode == ExtensionMode.PRIVATE_PREVIEW || p.extensionMode == ExtensionMode.ALL_PREVIEW)
        val geckoCanvasFull = full && (p.fullOverrides.startsWith("+AllTargets") || p.fullOverrides.contains("+CanvasRandomization"))
        val canvas = when {
            extCanvas && geckoCanvasFull -> "CONFLICT"
            extCanvas && !full && p.baselineEnabled && !p.baselineOverrides.contains("-CanvasRandomization") -> "CONFLICT"
            extCanvas -> "safari-preview"
            geckoCanvasFull -> "gecko"
            p.baselineEnabled && !p.baselineOverrides.contains("-CanvasRandomization") -> "gecko-baseline"
            else -> "none"
        }
        val audio = if (p.adguard) "adguard" else if (extHere) "safari-preview" else if (full) "gecko-standardized" else "none"
        return (if (p.adguard) "$canvas+adguard" else canvas) to audio
    }
}
