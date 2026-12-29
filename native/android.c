#include <jni.h>
#include <stdint.h>
#include <string.h>
#include "bridge.h"

#define JNI(name) Java_ru_er_1log_dictate_core_models_TinyNative_##name

JNIEXPORT jlong JNICALL JNI(open)(JNIEnv *env, jobject obj, jstring asr, jstring vad, jstring lang) {
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    if (!a) return 0;
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    const char *l = v ? (*env)->GetStringUTFChars(env, lang, NULL) : NULL;
    void *decoder = l ? dictate_open(a, v, l) : NULL;
    if (l) (*env)->ReleaseStringUTFChars(env, lang, l);
    if (v) (*env)->ReleaseStringUTFChars(env, vad, v);
    (*env)->ReleaseStringUTFChars(env, asr, a);
    return (jlong)(intptr_t)decoder;
}

JNIEXPORT jboolean JNICALL JNI(addLanguage)(JNIEnv *env, jobject obj, jlong handle, jstring lid, jstring asr, jstring lang) {
    const char *d = (*env)->GetStringUTFChars(env, lid, NULL);
    if (!d) return JNI_FALSE;
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    const char *l = a ? (*env)->GetStringUTFChars(env, lang, NULL) : NULL;
    int ok = l && dictate_add_language((void *)(intptr_t)handle, d, a, l);
    if (l) (*env)->ReleaseStringUTFChars(env, lang, l);
    if (a) (*env)->ReleaseStringUTFChars(env, asr, a);
    (*env)->ReleaseStringUTFChars(env, lid, d);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL JNI(decode)(JNIEnv *env, jobject obj, jlong handle, jfloatArray samples) {
    jsize n = (*env)->GetArrayLength(env, samples);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, samples, NULL);
    if (!pcm) return NULL;
    const char *result = dictate_decode((void *)(intptr_t)handle, pcm, n);
    (*env)->ReleaseFloatArrayElements(env, samples, pcm, JNI_ABORT);
    if (!result) return NULL;
    jsize len = (jsize)strlen(result);
    jbyteArray bytes = (*env)->NewByteArray(env, len);
    if (bytes && len) (*env)->SetByteArrayRegion(env, bytes, 0, len, (const jbyte *)result);
    return bytes;
}

JNIEXPORT void JNICALL JNI(close)(JNIEnv *env, jobject obj, jlong handle) {
    dictate_close((void *)(intptr_t)handle);
}
