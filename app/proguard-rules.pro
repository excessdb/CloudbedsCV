# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Preserve data models and Moshi adapters when release minification is enabled
-keep class com.example.data.model.** { *; }
-keep class com.example.ai.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

# The proxy URL and optional property selection are read via reflection.
-keep class com.example.BuildConfig {
    public static final java.lang.String PMS_PROXY_BASE_URL;
    public static final java.lang.String CLOUDBEDS_PROPERTY_ID;
}
