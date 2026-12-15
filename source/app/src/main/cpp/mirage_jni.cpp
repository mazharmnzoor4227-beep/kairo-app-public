#include <jni.h>
#include <string>
#include <vector>
#ifdef HAVE_CACTUS
#include "cactus.h"
#endif
extern "C" {
JNIEXPORT jboolean JNICALL
Java_com_mazharansari_lumi_Mirage_nativeLoad(JNIEnv* env, jobject, jobject buf, jint n) {
#ifdef HAVE_CACTUS
    auto* p = (const unsigned char*) env->GetDirectBufferAddress(buf);
    if (!p || n <= 0) return JNI_FALSE;
    return cactus_load(p, (unsigned long long) n) == 0 ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}
JNIEXPORT jstring JNICALL
Java_com_mazharansari_lumi_Mirage_nativeDescribe(JNIEnv* env, jobject, jbyteArray rgb, jint w, jint h) {
#ifdef HAVE_CACTUS
    jbyte* data = env->GetByteArrayElements(rgb, nullptr);
    if (!data) return nullptr;
    std::vector<char> out(65536);
    int rc = cactus_describe((const unsigned char*) data, w, h, nullptr, "en", nullptr, out.data(), (int) out.size());
    env->ReleaseByteArrayElements(rgb, data, JNI_ABORT);
    if (rc != 0) return nullptr;
    out.back() = 0;
    return env->NewStringUTF(out.data());
#else
    return nullptr;
#endif
}
}
