# Keep Vosk & JNA native JNI bindings intact for optimized release builds
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
-dontwarn java.awt.**
-dontwarn javax.management.**

# Keep Gson reflection models and OkHttp cleanly
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.jarvis.assistant.routines.** { *; }
-keep class com.jarvis.assistant.memory.** { *; }
-keep class com.jarvis.assistant.persona.** { *; }
-keep class com.jarvis.assistant.ui.orb.OrbConfig { *; }
-keep class com.jarvis.assistant.ui.orb.OrbPreset { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
