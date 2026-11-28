# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keep,includedescriptorclasses class com.movierecap.platform.**$$serializer { *; }
-keepclassmembers class com.movierecap.platform.** {
    *** Companion;
}
-keepclasseswithmembers class com.movierecap.platform.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Media3 / ExoPlayer
-dontwarn android.media3.**