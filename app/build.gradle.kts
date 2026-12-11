import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
// zip classes imported by name: inside a build script `java` is the Java plugin's extension, so X does not resolve
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ivanchanping.safari26"
    // GeckoView 162 aar-metadata: minCompileSdk=37, minCompileMinorSdk=2.
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.ivanchanping.safari26"
        minSdk = 26
        targetSdk = 36
        versionCode = 9
        versionName = "0.9"
        // Error/crash reporter host (Diag.kt), injected from CI secret SAFARI26_DIAG_HOST; blank = reporter off.
        val diagHost = providers.environmentVariable("SAFARI26_DIAG_HOST").orElse("").get().trimEnd('/')
        require(diagHost.isEmpty() || diagHost.matches(Regex("https://[A-Za-z0-9._:-]+")))
        buildConfigField("String", "DIAG_HOST", "\"$diagHost\"")
    }

    // One APK per ABI: arm64-v8a = the phone, x86_64 = redroid on the box (GeckoView's libxul is ~160 MB per ABI).
    splits {
        abi {
            isEnable = true
            reset()
            // Purpose: parity compares ARM64 only; shipping ABI selection is unchanged.
            // Invocation: CI passes parityEngine for both A/B packages.
            // Contract: never assemble an unsupported x86 parity package.
            // Verification: CI APK badging and guest ABI receipts.
            if (providers.gradleProperty("parityEngine").isPresent) include("arm64-v8a")
            else include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    // One fixed signing key for every build (local + CI) so each APK installs over the last.
    // CI decodes secret SAFARI26_DEBUG_KEYSTORE_BASE64 and exports SAFARI26_DEBUG_KEYSTORE_FILE; unset = box default debug key
    // (same key, SHA-256 EE:B7:99:52...2C:F3:1C:F7).
    signingConfigs {
        getByName("debug") {
            System.getenv("SAFARI26_DEBUG_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let {
                storeFile = file(it); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
            }
        }
    }

    // release = the build the phone runs (user 2026-12-10 "stop the debug build, do R8"). R8 shrinks + optimizes the app's own
    // code (developer.android.com Compose performance guide: "Build in Release Mode with R8"; debug mode "imposes a performance
    // cost"). Compatibility mode, not full mode (gradle.properties android.enableR8.fullMode=false), exactly like Firefox for
    // Android: R8 full mode crashed Fenix's GeckoView child-process start (Mozilla bug 1909511, still reopened). Signed with
    // the same fixed key as every earlier build so it installs over them. No resource shrinking (size only, not speed).
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
        // Purpose: isolate the engine A/B experiment from every installed shipping package.
        // Invocation: engine-parity.yml, assembleParity with -PparityEngine=stock|custom.
        // Contract: same R8/signing as release; only this build type receives a suffix or engine substitution.
        // Verification: CI records package ID, signer, resolved dependency and packaged native hashes.
        create("parity") {
            initWith(getByName("release"))
            val engine = providers.gradleProperty("parityEngine").orElse("stock").get()
            require(engine in setOf("stock", "custom"))
            applicationIdSuffix = ".engineparity.$engine"
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    tasks.withType<KotlinCompile>().configureEach { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }

    buildFeatures { compose = true; buildConfig = true }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Compress native libs in the APK (download size ~half; Android extracts them at install).
        jniLibs.useLegacyPackaging = true
    }
}

// Purpose: resolve the candidate's actual Maven coordinate only for the isolated parity build type.
// Invocation: -PparityEngine=custom; parityMaven and parityCoordinate come from the verified CI publication.
// Contract: release/debug retain libs.geckoview; no file dependency discards the candidate's transitive metadata.
// Verification: CI dependency report and APK libxul comparison against the selected AAR.
if (providers.gradleProperty("parityEngine").orNull == "custom") {
    configurations.matching { it.name.startsWith("parity", ignoreCase = true) }.configureEach {
        resolutionStrategy.dependencySubstitution {
            substitute(module("org.mozilla.geckoview:geckoview")).using(
                module(providers.gradleProperty("parityCoordinate").get())
            )
        }
    }
}

// iosSelectionHandles — iOS text-selection handles (a thin blue line over the selected line, round dot ABOVE the start
// handle and BELOW the end handle) instead of Gecko's raindrops. GeckoView draws its handles (AccessibleCaret) from
// chrome/toolkit/res/accessiblecaret.css inside the GeckoView AAR's assets/omni.ja and has no API to restyle them, so
// after merging assets we append overrides to that stylesheet. Runtime pref layout.accessiblecaret.always_tilt=true
// (Browser.kt YAML) makes the start handle ".left" and the end ".right" (AccessibleCaretManager::UpdateCaretsForAlwaysTilt).
// Caret x sits 18.5/34 = 54.41% across the caret host (AccessibleCaret.h CaretElementPosition = top-centre of the caret
// rect, width pref 34, margin-left pref -18.5); everything is in % of the host so page zoom keeps the sizes.
// #image (below the text) keeps its touch area, only its picture is removed. Text-field cursor (.normal) is unchanged.
val iosCaretCss = """

/* safari26-ios-handles */
:host(.left) > #image, :host(.right) > #image { background-image: none; }
:host(.left) > #text-overlay, :host(.right) > #text-overlay {
  position: relative; margin-left: 0; padding-left: 0; padding-right: 0;
}
:host(.left) > #text-overlay::before, :host(.right) > #text-overlay::before {
  content: ""; position: absolute; top: 0; bottom: 0; left: 51.47%; width: 5.88%; background: #0088FE;
}
:host(.left) > #text-overlay::after, :host(.right) > #text-overlay::after {
  content: ""; position: absolute; left: 39.71%; width: 29.41%; aspect-ratio: 1; border-radius: 50%; background: #0088FE;
}
:host(.left) > #text-overlay::after { bottom: 100%; }
:host(.right) > #text-overlay::after { top: 100%; }
"""

fun patchCaretCss(omni: File) {
    val cssPath = "chrome/toolkit/res/accessiblecaret.css"
    val tmp = File(omni.path + ".tmp")
    var state = "missing"
    ZipFile(omni).use { zin ->
        ZipOutputStream(tmp.outputStream()).use { zout ->
            for (e in zin.entries()) {
                var bytes = zin.getInputStream(e).readBytes()
                if (e.name == cssPath) {
                    val css = String(bytes, Charsets.UTF_8)
                    state = if (css.contains("safari26-ios-handles")) "already" else "patched"
                    if (state == "patched") bytes = (css + iosCaretCss).toByteArray(Charsets.UTF_8)
                }
                val out = ZipEntry(e.name).apply {
                    time = e.time; method = e.method
                    if (e.method == ZipEntry.STORED) {
                        size = bytes.size.toLong(); compressedSize = bytes.size.toLong()
                        crc = CRC32().apply { update(bytes) }.value
                    }
                }
                zout.putNextEntry(out); zout.write(bytes); zout.closeEntry()
            }
        }
    }
    check(state != "missing") { "safari26: $cssPath not found in $omni" }
    if (state == "patched") { check(omni.delete() && tmp.renameTo(omni)) { "safari26: could not replace $omni" } } else tmp.delete()
    println("safari26: caret css $state in $omni")
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") && !it.name.contains("Shader") && !it.name.contains("Test") }.configureEach {
    doLast {
        val omnis = outputs.files.asFileTree.matching { include("**/omni.ja") }.files
        check(omnis.isNotEmpty()) { "safari26: no omni.ja in $name outputs" }
        omnis.forEach { patchCaretCss(it) }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    // Haze 2.2 — backdrop blur for the tab-overview glass (pill, round buttons); API per haze docs/core-concepts.md
    implementation("dev.chrisbanes.haze:haze:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.geckoview)
    // Package app/src/main/baseline-prof.txt for ART profile-guided compilation in release builds.
    // On APK sideloads, ProfileInstaller schedules profile installation after the first frame; ART compilation can follow later.
    // Check device compilation state before attributing first-scroll performance to the profile.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // Hide IP Address > Through Tor: Tor inside the app (Guardian Project, Maven Central) — TorProxy.kt
    implementation("info.guardianproject:tor-android:0.4.9.18.1")
    // Reader view = Firefox's own readerview web extension (app/src/main/assets/extensions/readerview, MPL 2.0).
}
