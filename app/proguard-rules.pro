# Keep ExamBridge JS interface methods
-keepclassmembers class id.cbt.exambrowser.ui.ExamActivity$ExamJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
