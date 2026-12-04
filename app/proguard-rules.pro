# Library consumer rules (Compose, kotlinx.serialization, AndroidX) already ship their own
# keep rules, and every @Serializable class here is reached through its generated serializer,
# so the app needs no broad keep rules. Keep this file small: every rule here costs app size.

# Strip verbose logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
