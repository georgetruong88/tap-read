# Gson reflects over these
-keep class com.tapread.model.** { *; }
-keep class com.tapread.settings.Settings { *; }
-keep class com.tapread.comic.ComicOcr$Bubble { *; }
-keep class com.tapread.lookup.BookMeta { *; }
-keepattributes Signature, *Annotation*, EnclosingMethod, InnerClasses
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers,allowobfuscation class * { @com.google.gson.annotations.SerializedName <fields>; }

# pdfbox-android / junrar / okhttp
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
-dontwarn com.github.junrar.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn java.awt.**
-dontwarn org.slf4j.impl.StaticLoggerBinder
