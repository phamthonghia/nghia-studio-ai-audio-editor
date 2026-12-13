#include "track_mixer.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <fstream>
#include <vector>

namespace nghiastudio::dsp {

namespace {

void writeLe16(std::fstream& s, uint16_t v) {
    char b[2] = {
        static_cast<char>(v & 0xFF),
        static_cast<char>((v >> 8) & 0xFF)
    };
    s.write(b, 2);
}

void writeLe32(std::fstream& s, uint32_t v) {
    char b[4] = {
        static_cast<char>(v & 0xFF),
        static_cast<char>((v >> 8) & 0xFF),
        static_cast<char>((v >> 16) & 0xFF),
        static_cast<char>((v >> 24) & 0xFF)
    };
    s.write(b, 4);
}

std::vector<float> loadNormalizedPcm16(const std::string& path) {
    std::ifstream in(path, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return {};

    const size_t bytes = static_cast<size_t>(in.tellg());
    in.seekg(0, std::ios::beg);
    if (bytes < 2) return {};

    const size_t count = bytes / sizeof(int16_t);
    std::vector<int16_t> raw(count);
    in.read(reinterpret_cast<char*>(raw.data()), static_cast<std::streamsize>(count * sizeof(int16_t)));
    if (!in.good() && !in.eof()) return {};

    std::vector<float> out(count);
    for (size_t i = 0; i < count; ++i) {
        out[i] = static_cast<float>(raw[i]) / 32768.0f;
    }
    return out;
}

}  // namespace

bool MultiTrackMixer::mixToWav(
    const std::vector<MixTrackClip>& tracks,
    const std::string& outputWavPath,
    int sampleRate
) {
    if (tracks.empty() || sampleRate <= 0) return false;

    struct PreparedTrack {
        std::vector<float> audio;
        size_t timelineStartSample = 0;
        size_t fadeInSamples = 0;
        size_t fadeOutSamples = 0;
        float gain = 1.0f;
    };

    std::vector<PreparedTrack> prepared;
    prepared.reserve(tracks.size());
    size_t totalMixSamples = sampleRate;  // Tối thiểu 1 giây

    for (const auto& t : tracks) {
        std::vector<float> full = loadNormalizedPcm16(t.pcmFilePath);
        if (full.empty()) continue;

        const size_t trimStart = static_cast<size_t>(std::max(0.0f, t.trimStartSec) * sampleRate);
        const size_t trimEnd = static_cast<size_t>(std::max(0.0f, t.trimEndSec) * sampleRate);

        if (trimStart >= full.size()) continue;
        const size_t usableEnd = (full.size() > trimEnd) ? (full.size() - trimEnd) : trimStart;
        if (usableEnd <= trimStart) continue;

        PreparedTrack pt;
        pt.audio.assign(full.begin() + static_cast<long>(trimStart), full.begin() + static_cast<long>(usableEnd));
        pt.timelineStartSample = static_cast<size_t>(std::max(0.0f, t.startOffsetSec) * sampleRate);
        pt.fadeInSamples = static_cast<size_t>(std::max(0.0f, t.fadeInSec) * sampleRate);
        pt.fadeOutSamples = static_cast<size_t>(std::max(0.0f, t.fadeOutSec) * sampleRate);
        pt.gain = std::max(0.0f, std::min(2.0f, t.gain));

        totalMixSamples = std::max(totalMixSamples, pt.timelineStartSample + pt.audio.size());
        prepared.push_back(std::move(pt));
    }

    if (prepared.empty()) return false;

    std::vector<float> accum(totalMixSamples, 0.0f);

    for (const auto& pt : prepared) {
        const size_t n = pt.audio.size();
        for (size_t i = 0; i < n; ++i) {
            float env = 1.0f;
            if (pt.fadeInSamples > 0 && i < pt.fadeInSamples) {
                env *= static_cast<float>(i) / static_cast<float>(pt.fadeInSamples);
            }
            if (pt.fadeOutSamples > 0 && i + pt.fadeOutSamples > n) {
                const size_t rem = n - i;
                env *= static_cast<float>(rem) / static_cast<float>(pt.fadeOutSamples);
            }
            const size_t dstIdx = pt.timelineStartSample + i;
            if (dstIdx < accum.size()) {
                accum[dstIdx] += pt.audio[i] * pt.gain * env;
            }
        }
    }

    std::fstream out(outputWavPath, std::ios::binary | std::ios::out | std::ios::trunc);
    if (!out.is_open()) return false;

    const uint32_t dataSize = static_cast<uint32_t>(totalMixSamples * sizeof(int16_t));
    const uint16_t numChannels = 1;
    const uint16_t bitsPerSample = 16;
    const uint16_t blockAlign = numChannels * (bitsPerSample / 8);
    const uint32_t byteRate = static_cast<uint32_t>(sampleRate) * blockAlign;

    out.write("RIFF", 4);
    writeLe32(out, 36 + dataSize);
    out.write("WAVE", 4);
    out.write("fmt ", 4);
    writeLe32(out, 16);
    writeLe16(out, 1);
    writeLe16(out, numChannels);
    writeLe32(out, static_cast<uint32_t>(sampleRate));
    writeLe32(out, byteRate);
    writeLe16(out, blockAlign);
    writeLe16(out, bitsPerSample);
    out.write("data", 4);
    writeLe32(out, dataSize);

    for (size_t i = 0; i < totalMixSamples; ++i) {
        // Soft limiter nhẹ chống vỡ tiếng khi trộn nhiều track
        const float x = accum[i];
        const float soft = (std::fabs(x) > 0.85f) ? std::tanh(x) : x;
        const float clamped = std::max(-1.0f, std::min(1.0f, soft));
        const int16_t pcm = static_cast<int16_t>(std::lrintf(clamped * 32767.0f));
        writeLe16(out, static_cast<uint16_t>(pcm));
    }

    out.flush();
    return out.good();
}

}  // namespace nghiastudio::dsp
