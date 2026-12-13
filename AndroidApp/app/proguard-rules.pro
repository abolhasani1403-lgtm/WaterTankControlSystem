# AndroidApp/app/proguard-rules.pro
# Keep BLE-related classes
-keep class com.watertank.control.** { *; }
-keep class android.bluetooth.** { *; }

# Default ProGuard rules
-optimizationpasses 5
-dontusemixedcaseclassnames
-dontskipnonpubliclibraryclasses
-dontpreverify
-verbose
