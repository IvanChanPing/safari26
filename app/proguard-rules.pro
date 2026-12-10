# Safari26 release (R8) keep rules — user 2026-12-10 "stop the debug build, do R8".
# Rules follow Firefox for Android's own app rules (mozilla-firefox/firefox mobile/android/fenix/app/proguard-rules.pro).

# Keep Safari26 names readable in crash stack traces (the Diag crash reporter uploads them) while still letting R8 shrink and
# optimize — Fenix does the same for org.mozilla.fenix.
-keep,allowshrinking,allowoptimization class com.ivanchanping.safari26.** { *; }

# GeckoView built-ins (copied from Fenix). GeckoView's own consumer rules already keep SnakeYAML names (bug 2089508);
# DebugConfig is what our prefs config file (GeckoRuntimeSettings.configFilePath) is read into.
-dontwarn org.mozilla.geckoview.**
-keep class org.mozilla.gecko.util.DebugConfig { *; }

# Tor (info.guardianproject:tor-android) ships no consumer keep rules (its AAR has only R.txt); keep its JNI package whole so
# the native libtor finds every Java class, method and field name it was built against.
-keep class org.torproject.jni.** { *; }
