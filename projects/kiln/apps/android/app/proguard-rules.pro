# kotlinx.serialization models (core + app)
-keep,includedescriptorclasses class com.hejitech.kiln.**$$serializer { *; }
-keepclassmembers class com.hejitech.kiln.** { *** Companion; }
-keepclasseswithmembers class com.hejitech.kiln.** { kotlinx.serialization.KSerializer serializer(...); }
# The plugin bridge is called from JavaScript by name.
-keepclassmembers class com.hejitech.kiln.surface.** { @android.webkit.JavascriptInterface <methods>; }
