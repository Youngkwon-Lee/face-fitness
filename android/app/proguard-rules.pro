# MediaPipe Tasks uses JNI and protobuf-lite reflection.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn com.google.auto.value.**
-dontwarn javax.lang.model.**

# MediaPipe logs through Flogger, which finds its backend (DefaultPlatform) and the
# calling class by name at class init. Renaming or removing them makes FaceLandmarker
# fail with ExceptionInInitializerError in release builds only (issue #19, Galaxy S25).
-keep class com.google.common.flogger.** { *; }
-dontwarn com.google.common.flogger.**
