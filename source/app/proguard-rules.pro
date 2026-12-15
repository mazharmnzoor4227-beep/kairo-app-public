-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-keep class com.google.crypto.tink.** { *; }
-keep class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { *; }
-dontwarn com.google.crypto.tink.**

# sherpa-onnx JNI looks up these classes and fields by name
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.tukaani.xz.**
-dontwarn org.objectweb.asm.**
-dontwarn org.apache.commons.compress.harmony.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# pdfbox-android optional JP2 decoder not bundled
-dontwarn com.gemalto.jp2.**
-keep class com.tom_roush.pdfbox.** { *; }
