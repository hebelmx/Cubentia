# R8 keep rules owned by build-logic (cubentia.release). Libraries (Hilt, Compose, AndroidX)
# ship their own consumer rules; add app-specific rules here, never in :app.

# Keep line numbers for readable Android vitals stack traces; hide original file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# LiteRT (com.google.ai.edge.litert) JNI bridges used by continuous Quick Scan (QUICK_SCAN) and, in cornerR8, the
# legacy corner detector. Kept inert in builds without either, where LiteRT is absent from
# the classpath. Proven on a device by running LiteRtCornerDetectorDeviceTest and LiteRtStickerCenterDetectorDeviceTest
# against the opt-in R8 build type: -Pcubentia.cornerR8=true :app:connectedCornerR8AndroidTest.
-keepclasseswithmembernames,includedescriptorclasses class org.tensorflow.lite.** {
    native <methods>;
}
-keep class org.tensorflow.lite.NativeInterpreterWrapper** { *; }
-keep class org.tensorflow.lite.TensorImpl** { *; }
-keep class org.tensorflow.lite.TensorFlowLite { *; }
-keep class org.tensorflow.lite.Delegate { *; }
-keep class org.tensorflow.lite.DelegateFactory { *; }
-keep class org.tensorflow.lite.nnapi.NnApiDelegateImpl { *; }
-dontwarn org.tensorflow.lite.gpu.**
# LiteRT's AiPackModelProvider (Play AI-pack downloads) is unused; build-logic excludes ai-delivery for AD-13.
-dontwarn com.google.android.play.core.aipacks.**
