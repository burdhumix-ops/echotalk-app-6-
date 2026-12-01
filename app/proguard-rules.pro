# EchoTalks ProGuard / R8 Keep Rules

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlin & Coroutines
-keep class kotlin.Metadata { *; }
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Kotlinx Serialization & Supabase DTOs
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class co.znxdnd.echotalk.data.**$$serializer { *; }
-keepclassmembers class co.znxdnd.echotalk.data.** {
    *** Companion;
}
-keepclasseswithmembers class co.znxdnd.echotalk.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class co.znxdnd.echotalk.calling.**$$serializer { *; }
-keepclassmembers class co.znxdnd.echotalk.calling.** {
    *** Companion;
}

# Supabase & Ktor CIO
-dontwarn io.github.jan.supabase.**
-dontwarn io.ktor.**
-keep class io.ktor.** { *; }

# LiveKit & WebRTC
-keep class io.livekit.android.** { *; }
-keep class livekit.org.webrtc.** { *; }
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
-dontwarn io.livekit.android.**

# Room & Moshi
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}

# Firebase
-keepattributes Signature
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
}

# BuildConfig dynamic lookup
-keepclassmembers class co.znxdnd.echotalk.BuildConfig { *; }
