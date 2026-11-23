# Release shrinking. Keep this list to what the optimized artifact actually needs; a broad
# `com.newsreader.** { *; }` keep would disable shrinking for the whole app.

# Gson populates data models reflectively through their declared fields. R8 renames fields and
# removes the no-argument constructors unless they are kept, so keep only the model package.
-keepclassmembers class com.newsreader.data.model.** {
    <fields>;
}
-keep class com.newsreader.data.model.** {
    <init>(...);
}

# OkHttp's platform adapter and the optional TLS providers it probes for at runtime.
-keep class okhttp3.internal.platform.** { *; }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
