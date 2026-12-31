# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.

# Preserve line numbers, source file names, and generic signatures (Gson TypeToken)
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature
-renamesourcefileattribute SourceFile

# Media3 (ExoPlayer) ships its own consumer ProGuard rules for reflective classes.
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
