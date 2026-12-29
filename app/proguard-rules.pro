-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class **$$serializer { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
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

# Keep kotlinx.serialization models & Navigation @Serializable routes
-keep class com.example.common.** { *; }
-keep class com.example.data.room.** { *; }
-keep class com.example.data.repository.SavedCredential { *; }
-keep class com.example.services.ai.AiChatMessage { *; }
-keep class com.example.services.ai.SpeedReadResult { *; }
-keep class com.example.services.capture.MultiThreadDownloadTask { *; }
-keep class com.example.services.capture.DownloadTaskStatus { *; }
-keep class com.example.services.sync.** { *; }
-keep class com.example.core.reader.ReaderArticle { *; }
-keep class com.example.core.web.TranslatableSegment { *; }
-keep class com.example.core.web.ExtractionResult { *; }
-keep class com.example.ui.Route* { *; }

# Keep Room generated database & OkHttp/ZXing warnings silenced
-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class * extends androidx.room.RoomDatabase { *; }
