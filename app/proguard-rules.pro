# Keep kotlinx.serialization generated serializers for release builds.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep,includedescriptorclasses class com.tomi.app.domain.model.**$$serializer { *; }
-keepclassmembers class com.tomi.app.domain.model.** {
    *** Companion;
}
