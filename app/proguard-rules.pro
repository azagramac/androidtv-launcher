# Stack traces legibles
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Corrutinas
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembernames class kotlinx.** { volatile <fields>; }

# Coil 3 (Ktor/OkHttp/Okio opcionales)
-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn io.ktor.**
-dontwarn org.slf4j.**

# DataStore (protobuf lite de preferencias)
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# TvProvider: columnas leídas por reflexión interna de Program.fromCursor
-keep class androidx.tvprovider.media.tv.** { *; }
