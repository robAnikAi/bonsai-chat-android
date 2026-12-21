# kotlinx.serialization: keep generated serializers and @Serializable classes.
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-if @kotlinx.serialization.Serializable class **
-keep class <1> { *; }
-keep class <1>$$serializer { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
