# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class app.vara.**$$serializer { *; }
-keepclassmembers class app.vara.** { *** Companion; }
-keepclasseswithmembers class app.vara.** { kotlinx.serialization.KSerializer serializer(...); }
