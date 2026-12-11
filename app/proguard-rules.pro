# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class app.anots.** {
    *** Companion;
}
-keepclasseswithmembers class app.anots.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.anots.**$$serializer { *; }
# Bouncy Castle Argon2 (lightweight API only)
-keep class org.bouncycastle.crypto.generators.Argon2BytesGenerator { *; }
-dontwarn org.bouncycastle.**
-dontwarn okhttp3.internal.**
