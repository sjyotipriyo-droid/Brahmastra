# Brahmastra R8 / ProGuard Release Hardening Rules

# Strip debug/verbose/info logs from release APK
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep Kotlin metadata needed by Compose runtime
-keep class kotlin.Metadata { *; }
