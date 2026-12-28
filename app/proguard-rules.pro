# BILI currently has no reflection-based application models.

# Error summaries deliberately accept only known technical namespaces. Preserve throwable
# names and Media3 technical frames, including the audio/video renderers and parsers.
# Keeping only network/loader names loses the actual throw site of runtime failures.
# These rules still allow dead-code removal and optimization; messages/URLs stay private.
-keepnames class * extends java.lang.Throwable
-keep,allowoptimization,allowshrinking class androidx.media3.** { <methods>; }

# ViewRootImpl calls these hidden SurfaceView methods by name. The SDK stub does not declare
# them, so R8 would otherwise treat the overrides as unused and remove them.
-keepclassmembers class com.bili.tv.player.PlaybackSurface {
    public void surfaceDestroyed();
    public void surfaceCreated(android.view.SurfaceControl$Transaction);
}
