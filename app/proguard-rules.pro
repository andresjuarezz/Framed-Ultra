# Framed Ultra R8 / ProGuard Release Rules
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Framed Ultra AI JSON models & contracts
-keep class com.andres.framedultra.ai.** { *; }
-keepclassmembers class com.andres.framedultra.ai.** {
    *;
}

# kotlinx.serialization runtime & generated serializers
-keepclassmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.andres.framedultra.**$$serializer { *; }
-keepclassmembers class com.andres.framedultra.**$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn kotlinx.serialization.**

# OkHttp 4 & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# CameraX, Camera2Interop & ExtensionsManager
-keep class androidx.camera.camera2.** { *; }
-keep class androidx.camera.extensions.** { *; }
-keep class androidx.camera.core.** { *; }
-keep class androidx.camera.lifecycle.** { *; }
-keepclassmembers class * extends androidx.camera.core.impl.CameraFactory { *; }
-dontwarn androidx.camera.**

# DataStore & Coroutines
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}
-dontwarn sun.misc.Unsafe
