# Keep Kotlin <-> WebView JS bridge methods & serializable payloads
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class com.noteup.app.editor.** {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.noteup.app.editor.** { *; }
