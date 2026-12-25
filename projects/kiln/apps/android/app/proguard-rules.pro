# kotlinx.serialization models (core + app)
-keep,includedescriptorclasses class com.hejitech.kiln.**$$serializer { *; }
-keepclassmembers class com.hejitech.kiln.** { *** Companion; }
-keepclasseswithmembers class com.hejitech.kiln.** { kotlinx.serialization.KSerializer serializer(...); }
# The plugin bridge is called from JavaScript by name.
-keepclassmembers class com.hejitech.kiln.surface.** { @android.webkit.JavascriptInterface <methods>; }
# Libraries reached from native code by name (JNI callbacks, reflection): keep them whole (decision #98).
-keep class ai.moonshine.** { *; }
-keep class ai.onnxruntime.** { *; }
# Moonshine's model downloader (OkHttp) is never used: the models ship with Origami.
-dontwarn okhttp3.**
# Android's hidden APIs Origami reaches by reflection on its own image (FabricatedOverlay builder and the like).
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
