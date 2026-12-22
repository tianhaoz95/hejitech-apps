# Keep kotlinx.serialization models in core and wear
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.hejitech.roarly.core.**$$serializer { *; }
-keepclassmembers class com.hejitech.roarly.core.** {
    *** Companion;
}
-keepclasseswithmembers class com.hejitech.roarly.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.hejitech.roarly.core.** { *; }
