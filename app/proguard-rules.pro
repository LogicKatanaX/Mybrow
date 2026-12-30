-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.mybrow.app.browser.TabManager$WebBridge {
    *;
}
-keepclassmembers class com.mybrow.app.browser.TabManager$WebBridge {
    *;
}
-keepclassmembers class com.mybrow.app.sniffer.** {
    *;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-keep class com.wireguard.android.** { *; }
-keep class com.wireguard.config.** { *; }
-keepclassmembers class com.wireguard.android.backend.GoBackend** { *; }
-keep class androidx.media3.exoplayer.hls.** { *; }
-keep class androidx.media3.datasource.okhttp.** { *; }
