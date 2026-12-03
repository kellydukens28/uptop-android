# UpTop — règ R8
# Fonksyon sit la rele nan WebView (window.UpTopApp.*): yo pa dwe chanje non.
-keepattributes JavascriptInterface,*Annotation*,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class net.uptop.app.** { *; }
-renamesourcefileattribute SourceFile
