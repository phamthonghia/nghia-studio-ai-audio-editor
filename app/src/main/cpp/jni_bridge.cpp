#include <jni.h>
#include <cmath>
#include <memory>
#include <string>

#include "wav_writer.h"

namespace {
std::unique_ptr<nghiastudio::audio::SafeWavWriter> gWriter;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeStartWav(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jPath,
        jint sampleRate,
        jint channels) {
    if (jPath == nullptr) {
        return JNI_FALSE;
    }
    const char* cPath = env->GetStringUTFChars(jPath, nullptr);
    if (cPath == nullptr) {
        return JNI_FALSE;
    }
    std::string path(cPath);
    env->ReleaseStringUTFChars(jPath, cPath);

    gWriter = std::make_unique<nghiastudio::audio::SafeWavWriter>();
    return gWriter->open(path, sampleRate, channels, 16) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jfloat JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeWritePcm16AndGetPeak(
        JNIEnv* env,
        jobject /* thiz */,
        jshortArray jSamples,
        jint length) {
    if (gWriter == nullptr || !gWriter->isOpen() || jSamples == nullptr || length <= 0) {
        return 0.0f;
    }

    jshort* nativeSamples = env->GetShortArrayElements(jSamples, nullptr);
    if (nativeSamples == nullptr) {
        return 0.0f;
    }

    gWriter->appendPcm16(reinterpret_cast<const int16_t*>(nativeSamples), static_cast<size_t>(length));

    int maxAbs = 0;
    for (int i = 0; i < length; ++i) {
        int val = std::abs(static_cast<int>(nativeSamples[i]));
        if (val > maxAbs) {
            maxAbs = val;
        }
    }

    env->ReleaseShortArrayElements(jSamples, nativeSamples, JNI_ABORT);
    return static_cast<float>(maxAbs) / 32768.0f;
}

JNIEXPORT jboolean JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeFlushAndStopWav(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    if (gWriter == nullptr) {
        return JNI_FALSE;
    }
    gWriter->flushHeader();
    gWriter->close();
    gWriter.reset();
    return JNI_TRUE;
}

}  // extern "C"
