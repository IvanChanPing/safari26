# Safari26 release (R8) keep rules — user 2026-12-10 "stop the debug build, do R8".
# Rules follow Firefox for Android's own app rules (mozilla-firefox/firefox mobile/android/fenix/app/proguard-rules.pro).

# Keep Safari26 names readable in crash stack traces (the Diag crash reporter uploads them) while still letting R8 shrink and
# optimize — Fenix does the same for org.mozilla.fenix.
-keep,allowshrinking,allowoptimization class com.ivanchanping.safari26.** { *; }

# GeckoView built-ins (copied from Fenix). GeckoView's own consumer rules already keep SnakeYAML names (bug 2089508);
# DebugConfig is what our prefs config file (GeckoRuntimeSettings.configFilePath) is read into.
-dontwarn org.mozilla.geckoview.**
-keep class org.mozilla.gecko.util.DebugConfig { *; }

# tor-android 0.4.9.18.1 JNI: exported methods plus fields looked up with GetFieldID.
# The manifest owns the service entry point; the other JNI lookups target Android framework classes.
-keep class org.torproject.jni.TorService {
    public <init>();
    private long torConfiguration;
    private int torControlFd;
    private native boolean createTorConfiguration();
    private native void mainConfigurationFree();
    private static native java.io.FileDescriptor prepareFileDescriptor(java.lang.String);
    private native boolean mainConfigurationSetCommandLine(java.lang.String[]);
    private native boolean mainConfigurationSetupControlSocket();
    private native int runMain();
}
