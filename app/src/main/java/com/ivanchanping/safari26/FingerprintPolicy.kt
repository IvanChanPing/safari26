package com.ivanchanping.safari26

/**
 * FingerprintPolicy.kt — the ONE place that decides fingerprinting behaviour (package A of the peer design
 * agent-work/Codex/2026-10-29-read-this-chat-gpt-ses-https/docs/SAFARI_FP_IMPLEMENTATION_DESIGN.md §3).
 * Inputs: Settings > Advanced Tracking and Fingerprinting Protection scope (Off / Private Browsing / All Browsing),
 * Noise Engine (Safari / Firefox), the AdGuard Fingerprint Blocker switch (= Engine.ADGUARD, Browser.resolveFpPolicy) and
 * Strongest Protection. Output: an immutable ResolvedPolicy that Browser
 * .applyEngineSettings (engine), FpNoiseExt (extension) and Settings (status text) all read, so they cannot disagree.
 *  - Off means the advanced protection is off; Gecko's baseline protection stays on (baselineEnabled is always true).
 *  - Exactly one noise owner per readout: GECKO, SAFARI_PREVIEW or ADGUARD (both script engines cover pages only).
 *  - Strongest = "+AllTargets" in every context; canvas stays with Gecko except when AdGuard explicitly owns it.
 *  - Canvas/WebGL outside Strongest = Gecko CanvasRandomization + WebGLRandomization WITHOUT EfficientCanvasRandomization
 *    (CanvasUtils.cpp checks Efficient first and then only noises encoded images). Box canvas-tests 2026-12-10 (M2): photo
 *    resize max error 2, QR decodes, flat colours untouched; the old Safari-preview canvas threw page errors (M3). So the
 *    extension now does AUDIO only, in both scopes (user 2026-12-10: standard = strongest that breaks no websites).
 *  - Safari audio here is a PREVIEW (page world + same-origin frames, no workers, no native graph); capabilityStatus says so.
 * Purpose: AdGuard owns page canvas/audio in all scopes, including Strongest; no Safari noise or Gecko canvas noise.
 * Invocation: AdGuard Fingerprint Blocker switch, consumed by Browser and UserScripts.
 * Contract: Strongest keeps AllTargets with explicit canvas exclusions; baseline excludes the same targets.
 * Verification: tools/FingerprintPolicyCheck.kt covers all 36 engine/scope/Strongest/context combinations.
 */
object FingerprintPolicy {
    enum class Scope { OFF, PRIVATE, ALL }
    enum class Engine { FIREFOX, SAFARI, ADGUARD }
    enum class CanvasOwner { GECKO, SAFARI_PREVIEW, ADGUARD }
    enum class AudioOwner { GECKO_STANDARDIZED, SAFARI_PREVIEW, ADGUARD }
    enum class ExtensionMode(val wire: String) { OFF("off"), PRIVATE_AUDIO("private-audio"), ALL_AUDIO("all-audio"),
        PRIVATE_PREVIEW("private-preview"), ALL_PREVIEW("all-preview") }
    enum class Capability { READY, PARTIAL_PREVIEW }

    data class Resolved(val generation: Int, val scope: Scope, val engine: Engine, val strongest: Boolean,
                        val fullNormal: Boolean, val fullPrivate: Boolean, val baselineEnabled: Boolean,
                        val fullOverrides: String, val baselineOverrides: String,
                        val canvasOwner: CanvasOwner, val audioOwner: AudioOwner, val extensionMode: ExtensionMode,
                        val capability: Capability)

    /** Gecko RFPTargets used for the Safari-equivalent surfaces (every name checked against RFPTargets.inc). */
    val COMMON = listOf("ScreenRect", "ScreenAvailRect", "WindowOuterSize", "WindowScreenXY", "WindowInnerScreenXY",
        "NavigatorHWConcurrency", "SpeechSynthesis", "AudioContext", "AudioSampleRate", "WebGLRendererConstant",
        "WebGLVendorConstant", "FontVisibilityBaseSystem", "FontVisibilityLangPack")
    val GECKO_CANVAS = listOf("CanvasRandomization", "EfficientCanvasRandomization", "WebGLRandomization")

    fun scopeOf(pref: String?) = when (pref) { "All Browsing" -> Scope.ALL; "Off" -> Scope.OFF; else -> Scope.PRIVATE }
    fun engineOf(pref: String?) = when (pref) { "Firefox" -> Engine.FIREFOX; "AdGuard" -> Engine.ADGUARD; else -> Engine.SAFARI }

    fun resolve(scope: Scope, engine: Engine, strongest: Boolean, generation: Int): Resolved {
        val fullNormal = strongest || scope == Scope.ALL
        val fullPrivate = strongest || scope != Scope.OFF
        val adguard = engine == Engine.ADGUARD
        val canvas = if (adguard) CanvasOwner.ADGUARD else CanvasOwner.GECKO
        val audio = if (adguard) AudioOwner.ADGUARD else if (engine == Engine.SAFARI) AudioOwner.SAFARI_PREVIEW else AudioOwner.GECKO_STANDARDIZED
        val ext = when {
            engine != Engine.SAFARI -> ExtensionMode.OFF
            strongest -> ExtensionMode.ALL_AUDIO
            scope == Scope.OFF -> ExtensionMode.OFF
            scope == Scope.PRIVATE -> ExtensionMode.PRIVATE_AUDIO
            else -> ExtensionMode.ALL_AUDIO
        }
        val full = when {
            adguard -> ((if (strongest) listOf("+AllTargets") else COMMON.map { "+$it" }) + GECKO_CANVAS.map { "-$it" }).joinToString(",")
            strongest -> "+AllTargets"
            else -> ((COMMON + "CanvasRandomization" + "WebGLRandomization").map { "+$it" } + "-EfficientCanvasRandomization").joinToString(",")
        }
        // baseline (tabs outside the chosen scope): Gecko's own default set; only AdGuard removes Gecko's canvas noise.
        val baseline = if (adguard) GECKO_CANVAS.joinToString(",") { "-$it" } else ""
        return Resolved(generation, scope, engine, strongest, fullNormal, fullPrivate, true, full, baseline, canvas, audio, ext,
            // any active Safari preview (canvas or audio-only under Strongest) is page-world only, so never "READY" (review 2026-12-09)
            if (adguard || ext != ExtensionMode.OFF) Capability.PARTIAL_PREVIEW else Capability.READY)
    }

    /** Which noise owners are active for one browsing context (false = normal tab, true = private tab). */
    fun activeIn(p: Resolved, private: Boolean): Pair<String, String> {
        if (p.engine == Engine.ADGUARD) return "adguard" to "adguard"
        val full = if (private) p.fullPrivate else p.fullNormal
        val extHere = when (p.extensionMode) {
            ExtensionMode.OFF -> false
            ExtensionMode.PRIVATE_AUDIO, ExtensionMode.PRIVATE_PREVIEW -> private
            else -> true
        }
        val extCanvas = extHere && (p.extensionMode == ExtensionMode.PRIVATE_PREVIEW || p.extensionMode == ExtensionMode.ALL_PREVIEW)
        val geckoCanvasFull = full && (p.fullOverrides == "+AllTargets" || p.fullOverrides.contains("+CanvasRandomization"))
        val canvas = when {
            extCanvas && geckoCanvasFull -> "CONFLICT"
            extCanvas && !full && p.baselineEnabled && !p.baselineOverrides.contains("-CanvasRandomization") -> "CONFLICT"
            extCanvas -> "safari-preview"
            geckoCanvasFull -> "gecko"
            p.baselineEnabled && !p.baselineOverrides.contains("-CanvasRandomization") -> "gecko-baseline"
            else -> "none"
        }
        val audio = if (extHere) "safari-preview" else if (full) "gecko-standardized" else "none"
        return canvas to audio
    }
}
