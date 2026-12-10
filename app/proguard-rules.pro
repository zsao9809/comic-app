# kotlinx.serialization keeps generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.baimiao.reader.**$$serializer { *; }
-keepclassmembers class com.baimiao.reader.** { *** Companion; }
-keepclasseswithmembers class com.baimiao.reader.** { kotlinx.serialization.KSerializer serializer(...); }

# Room generated implementations are referenced from generated code only.
-keep class * extends androidx.room.RoomDatabase { *; }
