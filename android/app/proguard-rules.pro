# JNA looks up its Java bridge and Vosk native functions by name.
-keep class com.sun.jna.** { *; }
-keep class org.vosk.LibVosk { *; }
-keep class org.vosk.** extends com.sun.jna.PointerType { *; }

# JNA also contains optional desktop window helpers. Android has no AWT.
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window

# Preserve source locations for retracing crash reports.
-keepattributes SourceFile,LineNumberTable
