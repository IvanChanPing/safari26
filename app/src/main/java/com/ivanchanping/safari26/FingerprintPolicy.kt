package com.ivanchanping.safari26

/**
 * FingerprintPolicy.kt — the ONE place that decides fingerprinting behaviour (package A of the peer design
 * agent-work/Codex/2026-10-29-read-this-chat-gpt-ses-https/docs/SAFARI_FP_IMPLEMENTATION_DESIGN.md §3).
 * Inputs: Settings > Advanced Tracking and Fingerprinting Protection scope (Off / Private Browsing / All Browsing),
 * Noise Engine (Safari / Firefox) and Strongest Protection. Output: an immutable ResolvedPolicy that Browser
 * .applyEngineSettings (engine), FpNoiseExt (extension) and Settings (status text) all read, so they cannot disagree.
 *  - Off means the advanced protection is off; Gecko's baseline protection stays on (baselineEnabled is always true).
 *  - Exactly one noise owner per readout: canvasOwner GECKO (Gecko Canvas/EfficientCanvas/WebGL randomization) or
 *    SAFARI_PREVIEW (WebKit's algorithm in the fpnoise extension, page scope only, Gecko canvas targets removed).
 *  - Strongest = "+AllTargets" in every context; canvas stays with Gecko; Safari audio preview may still run.
 *  - Safari mode here is a PREVIEW (page world only, no workers, no native graph); capabilityStatus says so.
 * Pure Kotlin (no Android types) so tools/FingerprintPolicyCheck.kt can check all 24 combinations with kotlinc.
 */
object FingerprintPolicy {
    enum class Scope { OFF, PRIVATE, ALL }
    enum class Engine { FIREFOX, SAFARI }
    enum class CanvasOwner { GECKO, SAFARI_PREVIEW }
    enum class AudioOwner { GECKO_STANDARDIZED, SAFARI_PREVIEW }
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
    val GECKO_CANVAS_OFF = listOf("CanvasRandomization", "EfficientCanvasRandomization")

    fun scopeOf(pref: String?) = when (pref) { "All Browsing" -> Scope.ALL; "Off" -> Scope.OFF; else -> Scope.PRIVATE }
    fun engineOf(pref: String?) = if (pref == "Firefox") Engine.FIREFOX else Engine.SAFARI

    fun resolve(scope: Scope, engine: Engine, strongest: Boolean, generation: Int): Resolved {
        val fullNormal = strongest || scope == Scope.ALL
        val fullPrivate = strongest || scope != Scope.OFF
        val canvas = if (engine == Engine.FIREFOX || strongest) CanvasOwner.GECKO else CanvasOwner.SAFARI_PREVIEW
        val audio = if (engine == Engine.SAFARI) AudioOwner.SAFARI_PREVIEW else AudioOwner.GECKO_STANDARDIZED
        val ext = when {
            engine == Engine.FIREFOX -> ExtensionMode.OFF
            strongest -> ExtensionMode.ALL_AUDIO
            scope == Scope.OFF -> ExtensionMode.OFF
            scope == Scope.PRIVATE -> ExtensionMode.PRIVATE_PREVIEW
            else -> ExtensionMode.ALL_PREVIEW
        }
        val full = when {
            strongest -> "+AllTargets"
            canvas == CanvasOwner.GECKO -> (COMMON + GECKO_CANVAS).joinToString(",") { "+$it" }
            else -> (COMMON.map { "+$it" } + GECKO_CANVAS_OFF.map { "-$it" }).joinToString(",")
        }
        // baseline: Gecko's own default set, except that where the Safari preview canvas runs in EVERY tab (All Browsing)
        // the baseline canvas randomization is removed too, so a normal tab never has two canvas noise owners.
        val baseline = if (ext == ExtensionMode.ALL_PREVIEW) GECKO_CANVAS_OFF.joinToString(",") { "-$it" } else ""
        return Resolved(generation, scope, engine, strongest, fullNormal, fullPrivate, true, full, baseline, canvas, audio, ext,
            // any active Safari preview (canvas or audio-only under Strongest) is page-world only, so never "READY" (review 2026-12-09)
            if (ext != ExtensionMode.OFF) Capability.PARTIAL_PREVIEW else Capability.READY)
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
