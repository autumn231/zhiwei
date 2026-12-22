# Keep ONNX Runtime JNI classes & callbacks
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Keep SQLCipher JNI callbacks
-keep class net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**
