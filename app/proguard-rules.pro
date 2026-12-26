# Keep ONNX Runtime JNI classes & callbacks
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Keep SQLCipher JNI callbacks
-keep class net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**

# Preserve own app package hierarchy and class/member names while still allowing
# R8 dead-code shrinking and bytecode optimization. Avoids high-entropy single-letter
# obfuscation patterns that elevate heuristic false positives (e.g. a.gray.BulimiaTGen.f)
# and keeps crash stack traces readable.
-keepnames class app.zhiwei.chatreview.** { *; }
-keeppackagenames app.zhiwei.chatreview.**
-keepattributes SourceFile,LineNumberTable
