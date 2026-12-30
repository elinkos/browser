-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
-keepclassmembers class **$$serializer { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
    public static *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * {
    kotlinx.serialization.KSerializer serializer();
}
-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep all WebView @JavascriptInterface bridges (CsciVaultBridge, CsciTranslateBridge, CsciDownloadBridge)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep kotlinx.serialization models, Repositories & Navigation @Serializable routes
-keep class com.example.common.** { *; }
-keep class com.example.data.room.** { *; }
-keep class com.example.data.repository.** { *; }
-keep class com.example.services.ai.** { *; }
-keep class com.example.services.capture.** { *; }
-keep class com.example.services.sync.** { *; }
-keep class com.example.core.reader.** { *; }
-keep class com.example.core.web.** { *; }
-keep class com.example.ui.Route* { *; }

# Keep AndroidX WebKit, CameraX, ZXing & XML parser reflection targets
-keep class androidx.webkit.** { *; }
-keep class org.xmlpull.v1.** { *; }
-keep class com.google.zxing.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Silence benign optional dependency warnings
-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
