-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.mybrow.app.sniffer.** {
    *;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class com.wireguard.android.backend.** { *; }
