#include <jni.h>
#include <cmath>
#include <memory>
#include <string>
#include <vector>

#include "audio/wav_writer.h"
#include "ai/ai_denoiser.h"
#include "dsp/track_mixer.h"
#include "dsp/effects_chain.h"

namespace {
std::unique_ptr<nghiastudio::audio::SafeWavWriter> gWriter;
nghiastudio::ai::OfflineDenoiser gDenoiser;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeStartWav(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jPath,
        jint sampleRate,
        jint channels) {
    if (jPath == nullptr) return JNI_FALSE;
    const char* cPath = env->GetStringUTFChars(jPath, nullptr);
    if (cPath == nullptr) return JNI_FALSE;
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
    if (nativeSamples == nullptr) return 0.0f;

    gWriter->appendPcm16(reinterpret_cast<const int16_t*>(nativeSamples), static_cast<size_t>(length));

    int maxAbs = 0;
    for (int i = 0; i < length; ++i) {
        int val = std::abs(static_cast<int>(nativeSamples[i]));
        if (val > maxAbs) maxAbs = val;
    }

    env->ReleaseShortArrayElements(jSamples, nativeSamples, JNI_ABORT);
    return static_cast<float>(maxAbs) / 32768.0f;
}

JNIEXPORT jboolean JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeFlushAndStopWav(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    if (gWriter == nullptr) return JNI_FALSE;
    gWriter->flushHeader();
    gWriter->close();
    gWriter.reset();
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeLoadAiModel(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jModelPath) {
    if (jModelPath == nullptr) return gDenoiser.loadModel("") ? JNI_TRUE : JNI_FALSE;
    const char* cPath = env->GetStringUTFChars(jModelPath, nullptr);
    if (cPath == nullptr) return JNI_FALSE;
    std::string path(cPath);
    env->ReleaseStringUTFChars(jModelPath, cPath);
    return gDenoiser.loadModel(path) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeRunAiCleanWav(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jInputWav,
        jstring jOutputWav,
        jfloat noiseReduction,
        jfloat speechClarity) {
    if (jInputWav == nullptr || jOutputWav == nullptr) return -1;
    const char* cIn = env->GetStringUTFChars(jInputWav, nullptr);
    const char* cOut = env->GetStringUTFChars(jOutputWav, nullptr);
    if (cIn == nullptr || cOut == nullptr) {
        if (cIn) env->ReleaseStringUTFChars(jInputWav, cIn);
        if (cOut) env->ReleaseStringUTFChars(jOutputWav, cOut);
        return -1;
    }

    std::string inPath(cIn);
    std::string outPath(cOut);
    env->ReleaseStringUTFChars(jInputWav, cIn);
    env->ReleaseStringUTFChars(jOutputWav, cOut);

    nghiastudio::ai::DenoiseConfig cfg;
    cfg.noiseReduction = noiseReduction;
    cfg.speechClarity = speechClarity;
    return gDenoiser.processWavFile(inPath, outPath, cfg);
}

JNIEXPORT jboolean JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeMixTracksToWav(
        JNIEnv* env,
        jobject /* thiz */,
        jobjectArray jPcmPaths,
        jfloatArray jGains,
        jfloatArray jOffsetsSec,
        jfloatArray jTrimStartsSec,
        jfloatArray jTrimEndsSec,
        jfloatArray jFadeInsSec,
        jfloatArray jFadeOutsSec,
        jstring jOutputWav,
        jint sampleRate) {
    if (jPcmPaths == nullptr || jGains == nullptr || jOutputWav == nullptr) {
        return JNI_FALSE;
    }

    const jsize count = env->GetArrayLength(jPcmPaths);
    if (count <= 0) return JNI_FALSE;

    jfloat* gains = env->GetFloatArrayElements(jGains, nullptr);
    jfloat* offsets = jOffsetsSec ? env->GetFloatArrayElements(jOffsetsSec, nullptr) : nullptr;
    jfloat* trimStarts = jTrimStartsSec ? env->GetFloatArrayElements(jTrimStartsSec, nullptr) : nullptr;
    jfloat* trimEnds = jTrimEndsSec ? env->GetFloatArrayElements(jTrimEndsSec, nullptr) : nullptr;
    jfloat* fadeIns = jFadeInsSec ? env->GetFloatArrayElements(jFadeInsSec, nullptr) : nullptr;
    jfloat* fadeOuts = jFadeOutsSec ? env->GetFloatArrayElements(jFadeOutsSec, nullptr) : nullptr;

    std::vector<nghiastudio::dsp::MixTrackClip> clips;
    clips.reserve(static_cast<size_t>(count));

    for (jsize i = 0; i < count; ++i) {
        jstring jStr = static_cast<jstring>(env->GetObjectArrayElement(jPcmPaths, i));
        if (jStr == nullptr) continue;
        const char* cStr = env->GetStringUTFChars(jStr, nullptr);
        if (cStr != nullptr) {
            nghiastudio::dsp::MixTrackClip clip;
            clip.pcmFilePath = std::string(cStr);
            clip.gain = gains ? gains[i] : 1.0f;
            clip.startOffsetSec = offsets ? offsets[i] : 0.0f;
            clip.trimStartSec = trimStarts ? trimStarts[i] : 0.0f;
            clip.trimEndSec = trimEnds ? trimEnds[i] : 0.0f;
            clip.fadeInSec = fadeIns ? fadeIns[i] : 0.0f;
            clip.fadeOutSec = fadeOuts ? fadeOuts[i] : 0.0f;
            clips.push_back(std::move(clip));
            env->ReleaseStringUTFChars(jStr, cStr);
        }
        env->DeleteLocalRef(jStr);
    }

    if (gains) env->ReleaseFloatArrayElements(jGains, gains, JNI_ABORT);
    if (offsets) env->ReleaseFloatArrayElements(jOffsetsSec, offsets, JNI_ABORT);
    if (trimStarts) env->ReleaseFloatArrayElements(jTrimStartsSec, trimStarts, JNI_ABORT);
    if (trimEnds) env->ReleaseFloatArrayElements(jTrimEndsSec, trimEnds, JNI_ABORT);
    if (fadeIns) env->ReleaseFloatArrayElements(jFadeInsSec, fadeIns, JNI_ABORT);
    if (fadeOuts) env->ReleaseFloatArrayElements(jFadeOutsSec, fadeOuts, JNI_ABORT);

    const char* cOut = env->GetStringUTFChars(jOutputWav, nullptr);
    if (cOut == nullptr) return JNI_FALSE;
    std::string outPath(cOut);
    env->ReleaseStringUTFChars(jOutputWav, cOut);

    return nghiastudio::dsp::MultiTrackMixer::mixToWav(clips, outPath, sampleRate)
        ? JNI_TRUE
        : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_nghiastudio_audioeditor_audio_NativeAudioEngine_nativeApplyDspChainWav(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jInputWav,
        jstring jOutputWav,
        jboolean enabled,
        jfloat eqAmount,
        jfloat compressorAmount,
        jfloat deEsserAmount,
        jfloat limiterCeiling,
        jboolean buzzEnabled,
        jfloat buzzAmount) {
    if (jInputWav == nullptr || jOutputWav == nullptr) return JNI_FALSE;
    const char* cIn = env->GetStringUTFChars(jInputWav, nullptr);
    const char* cOut = env->GetStringUTFChars(jOutputWav, nullptr);
    if (cIn == nullptr || cOut == nullptr) {
        if (cIn) env->ReleaseStringUTFChars(jInputWav, cIn);
        if (cOut) env->ReleaseStringUTFChars(jOutputWav, cOut);
        return JNI_FALSE;
    }

    std::string inPath(cIn);
    std::string outPath(cOut);
    env->ReleaseStringUTFChars(jInputWav, cIn);
    env->ReleaseStringUTFChars(jOutputWav, cOut);

    nghiastudio::dsp::DspChainConfig cfg;
    cfg.enabled = (enabled == JNI_TRUE);
    cfg.eqAmount = eqAmount;
    cfg.compressorAmount = compressorAmount;
    cfg.deEsserAmount = deEsserAmount;
    cfg.limiterCeiling = limiterCeiling;
    cfg.buzzEnabled = (buzzEnabled == JNI_TRUE);
    cfg.buzzAmount = buzzAmount;

    return nghiastudio::dsp::EffectsChain::processWavFile(inPath, outPath, cfg)
        ? JNI_TRUE
        : JNI_FALSE;
}

}  // extern "C"
