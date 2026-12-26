# Preserve runtime metadata for Android and Kotlin serializers.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
# The glasses SDK looks up its listeners and transport types at runtime.
-keep class com.rokid.** { *; }
-keep interface com.rokid.** { *; }
-keepclassmembers class * implements com.rokid.** { public *; }
-keep class com.jsos.extension.phone.** { *; }
# Retain the device accessor used by the direct transport.
-keepclassmembers class * { public java.lang.String getDeviceId(); }
