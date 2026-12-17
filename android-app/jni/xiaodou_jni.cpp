// 小豆 App 的 JNI 桥：只做 Java 类型转换，推理逻辑全在 xiaodou_core.h
#include <jni.h>
#include <android/log.h>
#include <string>
#include <cstring>

#include "xiaodou_core.h"

#define TAG "XiaodouJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_xiaodou_app_Llama_nativeLoad(JNIEnv * env, jclass, jstring jpath, jint nThreads, jint nCtx) {
    const char * path = env->GetStringUTFChars(jpath, nullptr);
    XiaodouModel * m = xd_load(path, nThreads, nCtx);
    env->ReleaseStringUTFChars(jpath, path);
    if (!m) {
        LOGE("load model failed");
        return 0;
    }
    LOGI("model loaded: ctx=%d threads=%d", nCtx, nThreads);
    return (jlong) m;
}

JNIEXPORT void JNICALL
Java_com_xiaodou_app_Llama_nativeFree(JNIEnv *, jclass, jlong handle) {
    xd_free((XiaodouModel *) handle);
}

JNIEXPORT jstring JNICALL
Java_com_xiaodou_app_Llama_nativeChat(JNIEnv * env, jclass, jlong handle,
                                      jstring jprompt, jint maxNew,
                                      jfloat temp, jfloat topP, jint topK,
                                      jobject callback) {
    XiaodouModel * m = (XiaodouModel *) handle;
    if (!m) return env->NewStringUTF("");

    jclass cbCls = env->GetObjectClass(callback);
    jmethodID onToken = env->GetMethodID(cbCls, "onToken", "(Ljava/lang/String;)V");

    const char * p = env->GetStringUTFChars(jprompt, nullptr);
    std::string prompt(p);
    env->ReleaseStringUTFChars(jprompt, p);

    std::string full = xd_chat(m, prompt, maxNew, temp, topP, topK,
        [&](const std::string & piece) {
            jstring js = env->NewStringUTF(piece.c_str());
            env->CallVoidMethod(callback, onToken, js);
            env->DeleteLocalRef(js);
        });

    return env->NewStringUTF(full.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_xiaodou_app_Llama_nativeInfo(JNIEnv * env, jclass, jlong handle) {
    XiaodouModel * m = (XiaodouModel *) handle;
    if (!m || !m->model) return env->NewStringUTF("");
    char buf[256];
    snprintf(buf, sizeof(buf), "n_ctx_train=%d n_params=%lld",
             llama_model_n_ctx_train(m->model),
             (long long) llama_model_n_params(m->model));
    return env->NewStringUTF(buf);
}

} // extern "C"
