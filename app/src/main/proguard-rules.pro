# SystemUI unparcels the target by its fully qualified name.
-keep class com.android.systemui.mediaprojection.MediaProjectionCaptureTarget { *; }

# ── FPS Stats: Keep Gson-serialized data classes ──
# Gson uses reflection to map JSON keys to field names.
# R8 would obfuscate these fields, causing silent data loss.
-keep class org.yasvara.pentas.data.fpsstats.PerformanceSample { *; }
-keep class org.yasvara.pentas.data.fpsstats.ThreadInfo { *; }
-keep class org.yasvara.pentas.data.fpsstats.ThreadSnapshot { *; }
-keep class org.yasvara.pentas.data.fpsstats.SessionSummary { *; }
-keep class org.yasvara.pentas.data.fpsstats.FpsStatsSession { *; }
-keep class org.yasvara.pentas.data.fpsstats.SessionListItem { *; }

# Preserve generic type signatures — Gson needs these to deserialize
# List<PerformanceSample>, List<ThreadSnapshot>, etc. inside data classes.
-keepattributes Signature
-keepattributes *Annotation*
