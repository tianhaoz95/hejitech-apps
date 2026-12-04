-keepattributes *Annotation*, InnerClasses, Signature
-keep,includedescriptorclasses class com.hejitech.folio.core.**$$serializer { *; }
-keepclassmembers class com.hejitech.folio.core.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn org.slf4j.**
