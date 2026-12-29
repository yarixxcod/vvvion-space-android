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

# WebRTC is called from its native part by name.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# Formulas: the drawing finds its commands and fonts by name.
-keep class org.scilab.forge.jlatexmath.** { *; }
-keep class ru.noties.jlatexmath.** { *; }
-dontwarn org.scilab.forge.jlatexmath.**

# Books: jsoup names optional annotations and an optional regex engine.
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
