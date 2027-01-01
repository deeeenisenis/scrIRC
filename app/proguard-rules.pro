# ---------------------------------------------------------------------------
# KICL 9.0.0 (org.kitteh.irc:client-lib) and its runtime dependencies.
# Release builds currently do not enable minification, but these rules keep
# R8/ProGuard safe if `isMinifyEnabled = true` is turned on later.
# ---------------------------------------------------------------------------

# KICL registers its event listeners through MBassador, which reflects on
# methods annotated with @Handler in classes such as KiclEventAdapter.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod

-keep class org.kitteh.irc.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class com.scrirc.engine.KiclEventAdapter { *; }

-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler <methods>;
}

# Netty (bundled transport of KICL) ships its own consumer rules; silence
# optional dependencies it may reference.
-dontwarn io.netty.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
