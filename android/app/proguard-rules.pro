-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keep class space.vvvion.app.FcmInit { *; }
-keep class space.vvvion.app.PushService { *; }
-dontwarn com.google.firebase.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**

# Gomobile binds the generated Java names from JNI.
-keep class io.nekohasekai.libbox.** { *; }
-keep class go.** { *; }
