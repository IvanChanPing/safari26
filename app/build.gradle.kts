import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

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
        versionCode = 2
        versionName = "0.2"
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
            include("arm64-v8a", "x86_64")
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

    buildTypes { release { isMinifyEnabled = false } }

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

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.geckoview)
    // Reader view: Mozilla Readability port. Its pom drags okhttp 3 / jackson / logback; Reader only needs jsoup.
    implementation(libs.readability4j) {
        exclude(group = "com.squareup.okhttp3"); exclude(group = "com.fasterxml.jackson.module")
        exclude(group = "ch.qos.logback"); exclude(group = "com.googlecode.java-diff-utils")
    }
    implementation(libs.jsoup)
}
