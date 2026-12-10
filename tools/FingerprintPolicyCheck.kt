// Package A acceptance P01 (peer design §10): all 36 combinations of engine x scope x Strongest x context.
// Run: kotlinc tools/FingerprintPolicyCheck.kt app/src/main/java/com/ivanchanping/safari26/FingerprintPolicy.kt -include-runtime -d build/fpc.jar && java -jar build/fpc.jar
// Resolver-level only: it does not prove what Gecko or the extension do at runtime (acceptance P02-P05 need a device run).
import com.ivanchanping.safari26.FingerprintPolicy as P
fun main() {
    var fails = 0; var n = 0
    for (e in P.Engine.values()) for (s in P.Scope.values()) for (st in listOf(false, true)) for (priv in listOf(false, true)) {
        n++
        val r = P.resolve(s, e, st, 1)
        val (canvas, audio) = P.activeIn(r, priv)
        val fullHere = if (priv) r.fullPrivate else r.fullNormal
        val expFull = st || s == P.Scope.ALL || (priv && s == P.Scope.PRIVATE)
        val problems = mutableListOf<String>()
        if (fullHere != expFull) problems += "full=$fullHere expected $expFull"
        if (canvas == "CONFLICT") problems += "two canvas owners"
        if (!r.baselineEnabled) problems += "baseline off"
        if (e == P.Engine.FIREFOX && (canvas == "safari-preview" || audio == "safari-preview")) problems += "safari noise in firefox mode"
        if (st && canvas == "safari-preview") problems += "extension canvas under Strongest"
        if (e != P.Engine.ADGUARD && canvas == "safari-preview") problems += "extension canvas (threw page errors, canvas-tests M3)"
        if (e != P.Engine.ADGUARD && fullHere && canvas != "gecko") problems += "engine canvas missing where full applies"
        if (e != P.Engine.ADGUARD && !st && !r.fullOverrides.split(',').contains("-EfficientCanvasRandomization")) problems += "efficient mode masks pixel noise"
        if (e == P.Engine.ADGUARD) {
            if (canvas != "adguard" || audio != "adguard") problems += "AdGuard missing"
            if (r.extensionMode != P.ExtensionMode.OFF) problems += "Safari noise overlaps AdGuard"
            for (target in P.GECKO_CANVAS) {
                if (!r.fullOverrides.split(',').contains("-$target")) problems += "full $target not excluded"
                if (!r.baselineOverrides.split(',').contains("-$target")) problems += "baseline $target not excluded"
            }
            if (st && !r.fullOverrides.startsWith("+AllTargets,")) problems += "Strongest protections lost"
        }
        println("%-7s %-7s strongest=%-5s private=%-5s full=%-5s canvas=%-22s audio=%-18s ext=%s %s".format(
            e, s, st, priv, fullHere, canvas, audio, r.extensionMode.wire, if (problems.isEmpty()) "OK" else "FAIL " + problems))
        // independent expectations (written from the design table, not from resolve()):
        val expExt = when { e != P.Engine.SAFARI -> "off"; st -> "all-audio"; s == P.Scope.OFF -> "off"; s == P.Scope.PRIVATE -> "private-audio"; else -> "all-audio" }
        if (r.extensionMode.wire != expExt) problems += "ext=${r.extensionMode.wire} expected $expExt"
        val expCap = if (expExt == "off" && e != P.Engine.ADGUARD) P.Capability.READY else P.Capability.PARTIAL_PREVIEW
        if (r.capability != expCap) problems += "capability=${r.capability} expected $expCap"
        val expBase = if (e == P.Engine.ADGUARD) "-CanvasRandomization,-EfficientCanvasRandomization,-WebGLRandomization"
            else ""
        if (r.baselineOverrides != expBase) problems += "baseline=${r.baselineOverrides} expected $expBase"
        if (problems.isNotEmpty()) fails++
    }
    println("$n cases, $fails failed"); if (fails > 0) kotlin.system.exitProcess(1)
}
