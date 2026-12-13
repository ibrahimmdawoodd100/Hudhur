# Rules for Firestore models are shipped by :core (consumer-rules.pro).

# Map picker bridge (map.html -> Android.pick / Android.ready)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
