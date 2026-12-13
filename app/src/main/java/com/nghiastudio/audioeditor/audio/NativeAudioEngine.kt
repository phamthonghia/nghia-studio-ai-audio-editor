package com.nghiastudio.audioeditor.audio

class NativeAudioEngine {
    init {
        System.loadLibrary("nghiastudio_dsp")
    }

    external fun nativeStartWav(filePath: String, sampleRate: Int, channels: Int): Boolean
    external fun nativeWritePcm16AndGetPeak(samples: ShortArray, length: Int): Float
    external fun nativeFlushAndStopWav(): Boolean
    external fun nativeLoadAiModel(modelPath: String): Boolean
    external fun nativeRunAiCleanWav(
        inputWavPath: String,
        outputWavPath: String,
        noiseReduction: Float,
        speechClarity: Float
    ): Int
}
