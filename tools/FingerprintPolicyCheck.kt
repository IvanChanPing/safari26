// Package A acceptance P01 (peer design §10): all 48 combinations of engine x AdGuard x scope x Strongest x context.
// Run: kotlinc tools/FingerprintPolicyCheck.kt app/src/main/java/com/ivanchanping/safari26/FingerprintPolicy.kt -include-runtime -d build/fpc.jar && java -jar build/fpc.jar
// Resolver-level only: it does not prove what Gecko or the extension do at runtime (acceptance P02-P05 need a device run).
import com.ivanchanping.safari26.FingerprintPolicy as P
fun main() {
    var fails = 0; var n = 0
    for (e in P.Engine.values()) for (ag in listOf(false, true)) for (s in P.Scope.values()) for (st in listOf(false, true)) for (priv in listOf(false, true)) {
        n++
        val r = P.resolve(s, e, st, 1, adguard = ag)
        val (canvas, audio) = P.activeIn(r, priv)
        val fullHere = if (priv) r.fullPrivate else r.fullNormal
        val expFull = st || s == P.Scope.ALL || (priv && s == P.Scope.PRIVATE)
        val problems = mutableListOf<String>()
        if (fullHere != expFull) problems += "full=$fullHere expected $expFull"
        if (canvas == "CONFLICT") problems += "two canvas owners"
        if (!r.baselineEnabled) problems += "baseline off"
        if (e == P.Engine.FIREFOX && canvas == "safari-preview") problems += "safari canvas noise in firefox mode"
        if (st && canvas == "safari-preview") problems += "extension canvas under Strongest"
        if (canvas.startsWith("safari-preview")) problems += "extension canvas (threw page errors, canvas-tests M3)"
        if (fullHere && canvas.removeSuffix("+adguard") != "gecko") problems += "engine canvas missing where full applies"
        if (!st && !r.fullOverrides.split(',').contains("-EfficientCanvasRandomization")) problems += "efficient mode masks pixel noise"
        if (ag) {   // AdGuard = add-on (user 2026-12-10): engine targets unchanged, one page-script audio hook
            if (!canvas.endsWith("+adguard") || audio != "adguard") problems += "AdGuard missing"
            if (r.extensionMode != P.ExtensionMode.OFF) problems += "Safari audio overlaps AdGuard"
            if (r.fullOverrides != P.resolve(s, e, st, 1).fullOverrides) problems += "AdGuard changed engine targets"
        }
        // Strongest per engine, written from the design (not from resolve()): Firefox = Tor-style filler, Safari = V5
        val expStrong = if (e == P.Engine.FIREFOX) "+AllTargets,-SpeechSynthesis,-JSDateTimeUTC,-ReduceTimerPrecision"
            else "+AllTargets,-CanvasImageExtractionPrompt,-CanvasExtractionBeforeUserInputIsBlocked,-EfficientCanvasRandomization,-SpeechSynthesis,-JSDateTimeUTC,-ReduceTimerPrecision"
        if (st && r.fullOverrides != expStrong) problems += "strongest=${r.fullOverrides} expected $expStrong"
        println("%-7s adguard=%-5s %-7s strongest=%-5s private=%-5s full=%-5s canvas=%-22s audio=%-18s ext=%s %s".format(
            e, ag, s, st, priv, fullHere, canvas, audio, r.extensionMode.wire, if (problems.isEmpty()) "OK" else "FAIL " + problems))
        // independent expectations (written from the design table, not from resolve()):
        val expExt = when { ag -> "off"; st -> "all-audio"; s == P.Scope.OFF -> "off"; s == P.Scope.PRIVATE -> "private-audio"; else -> "all-audio" }
        if (r.extensionMode.wire != expExt) problems += "ext=${r.extensionMode.wire} expected $expExt"
        val expCap = if (expExt == "off" && !ag) P.Capability.READY else P.Capability.PARTIAL_PREVIEW
        if (r.capability != expCap) problems += "capability=${r.capability} expected $expCap"
        val expBase = ""
        if (r.baselineOverrides != expBase) problems += "baseline=${r.baselineOverrides} expected $expBase"
        if (problems.isNotEmpty()) fails++
    }
    println("$n cases, $fails failed"); if (fails > 0) kotlin.system.exitProcess(1)
}
