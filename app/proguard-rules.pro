# Keep WebView JavaScript bridge methods
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep data models & IPC protocol constants
-keep class com.volam.cloneandroid.data.** { *; }
-keep class com.volam.cloneandroid.worker.SlotProtocol { *; }

# Keep Android entry points
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.app.Application

# Keep org.json & coroutines metadata
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn org.json.**
