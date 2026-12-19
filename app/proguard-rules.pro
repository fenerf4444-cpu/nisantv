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

# ---- Nisan TV release rules ----
# Keep readable crash stack traces in Play Console (upload mapping.txt automatically via AAB).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room entities / DAOs are generated & kept by Room's consumer rules; keep entity field names
# explicitly as an extra safety net for raw-query helpers.
-keep class com.example.data.** extends java.lang.Object { <fields>; }

# WorkManager instantiates workers reflectively.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# OkHttp optional platform classes.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
