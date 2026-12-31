# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.

# Preserve line numbers and source file names for stack trace debugging
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Media3 (ExoPlayer) ProGuard Rules
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Direct JNI / Rust Native Bindings ProGuard Rules
-keep class com.example.stickerme.native.** { *; }
-keepclassmembers class * {
    native <methods>;
}
-keepclasseswithmembernames class * {
    native <methods>;
}

# StickerMe Core Models and App Classes
-keep class com.example.stickerme.data.** { *; }
-keep class com.example.stickerme.engine.** { *; }
-keep class com.example.stickerme.provider.** { *; }
