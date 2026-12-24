# Keep Kotlin -> WebView JS bridge annotations
-keepattributes *Annotation*
-keepclassmembers class com.noteup.app.editor.** {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.noteup.app.editor.EditorBridgeModels** { *; }
