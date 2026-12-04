# kotlinx.serialization and OkHttp ship their own R8 rules; keep Folio's @Serializable models
# intact so field names match the Worker's JSON.
-keepattributes *Annotation*, InnerClasses, Signature
-keep,includedescriptorclasses class com.hejitech.folio.core.**$$serializer { *; }
-keepclassmembers class com.hejitech.folio.core.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn org.slf4j.**
