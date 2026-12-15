#include <jni.h>
#include <string>
#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "CadFlowNDK", __VA_ARGS__)

/**
 * Native C++ JNI extension hook for high-speed binary .DWG (LibreDWG / ODA)
 * and .GLB/.GLTF (tinygltf / Filament) parsing off the JVM heap.
 */
extern "C" JNIEXPORT jstring JNICALL
Java_com_cadflow_nativecad_domain_engine_NativeCadBridge_nativeInspectDwgHeader(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray headerBytes
) {
    jsize len = env->GetArrayLength(headerBytes);
    if (len < 6) return env->NewStringUTF("UNKNOWN");
    jbyte buf[7] = {0};
    env->GetByteArrayRegion(headerBytes, 0, 6, buf);
    std::string sig(reinterpret_cast<char*>(buf), 6);
    LOGI("Inspected DWG signature in NDK: %s", sig.c_str());
    return env->NewStringUTF(sig.c_str());
}
