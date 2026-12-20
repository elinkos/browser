-keepattributes *Annotation*
-keepclassmembers class **$$serializer { *; }
-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class fqcn.of.javascript.interface.for.webview {
   public *;
}
