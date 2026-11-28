# Keep stack traces readable
-keepattributes SourceFile,LineNumberTable
-dontwarn org.osmdroid.**
-keep class org.osmdroid.** { *; }
-dontwarn com.google.zxing.**
-dontwarn org.slf4j.**
