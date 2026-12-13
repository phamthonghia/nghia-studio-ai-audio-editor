#include "ai_denoiser.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <fstream>
#include <vector>

namespace nghiastudio::ai {

namespace {

struct WavData {
    int sampleRate = 44100;
    int channels = 1;
    int bitsPerSample = 16;
    std::vector<int16_t> samples;
};

uint16_t readLe16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

uint32_t readLe32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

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

bool readPcm16Wav(const std::string& path, WavData& out) {
    std::ifstream in(path, std::ios::binary);
    if (!in.is_open()) return false;

    in.seekg(0, std::ios::end);
    const size_t fileSize = static_cast<size_t>(in.tellg());
    in.seekg(0, std::ios::beg);
    if (fileSize < 44) return false;

    std::vector<uint8_t> bytes(fileSize);
    in.read(reinterpret_cast<char*>(bytes.data()), static_cast<std::streamsize>(fileSize));
    if (!in.good() && !in.eof()) return false;

    if (std::string(reinterpret_cast<const char*>(bytes.data()), 4) != "RIFF" ||
        std::string(reinterpret_cast<const char*>(bytes.data() + 8), 4) != "WAVE") {
        return false;
    }

    size_t offset = 12;
    uint32_t dataOffset = 0;
    uint32_t dataSize = 0;

    while (offset + 8 <= fileSize) {
        std::string chunkId(reinterpret_cast<const char*>(bytes.data() + offset), 4);
        uint32_t chunkSize = readLe32(bytes.data() + offset + 4);
        if (chunkId == "fmt " && offset + 8 + 16 <= fileSize) {
            out.channels = readLe16(bytes.data() + offset + 10);
            out.sampleRate = static_cast<int>(readLe32(bytes.data() + offset + 12));
            out.bitsPerSample = readLe16(bytes.data() + offset + 22);
        } else if (chunkId == "data") {
            dataOffset = static_cast<uint32_t>(offset + 8);
            dataSize = std::min(chunkSize, static_cast<uint32_t>(fileSize - (offset + 8)));
            break;
        }
        offset += 8 + static_cast<size_t>(chunkSize) + (chunkSize % 2);
    }

    if (dataOffset == 0 || dataSize == 0 || out.bitsPerSample != 16) {
        return false;
    }

    const size_t sampleCount = dataSize / sizeof(int16_t);
    out.samples.resize(sampleCount);
    for (size_t i = 0; i < sampleCount; ++i) {
        out.samples[i] = static_cast<int16_t>(readLe16(bytes.data() + dataOffset + i * 2));
    }
    return true;
}

bool writePcm16Wav(const std::string& path, int sampleRate, int channels, const std::vector<float>& normSamples) {
    std::fstream out(path, std::ios::binary | std::ios::out | std::ios::trunc);
    if (!out.is_open()) return false;

    const uint32_t sampleCount = static_cast<uint32_t>(normSamples.size());
    const uint32_t dataSize = sampleCount * 2;
    const uint16_t blockAlign = static_cast<uint16_t>(channels * 2);
    const uint32_t byteRate = static_cast<uint32_t>(sampleRate) * blockAlign;

    out.write("RIFF", 4);
    writeLe32(out, 36 + dataSize);
    out.write("WAVE", 4);
    out.write("fmt ", 4);
    writeLe32(out, 16);
    writeLe16(out, 1);
    writeLe16(out, static_cast<uint16_t>(channels));
    writeLe32(out, static_cast<uint32_t>(sampleRate));
    writeLe32(out, byteRate);
    writeLe16(out, blockAlign);
    writeLe16(out, 16);
    out.write("data", 4);
    writeLe32(out, dataSize);

    for (size_t i = 0; i < sampleCount; ++i) {
        float clamped = std::max(-1.0f, std::min(1.0f, normSamples[i]));
        int16_t pcm = static_cast<int16_t>(std::lrintf(clamped * 32767.0f));
        writeLe16(out, static_cast<uint16_t>(pcm));
    }
    out.flush();
    return out.good();
}

}  // namespace

bool OfflineDenoiser::loadModel(const std::string& modelPath) {
    if (modelPath.empty()) {
        modelLoaded_ = false;
        loadedModelPath_.clear();
        return false;
    }
    std::ifstream f(modelPath, std::ios::binary | std::ios::ate);
    if (!f.is_open() || f.tellg() <= 0) {
        modelLoaded_ = false;
        loadedModelPath_.clear();
        return false;
    }
    modelLoaded_ = true;
    loadedModelPath_ = modelPath;
    return true;
}

int OfflineDenoiser::processWavFile(
    const std::string& inputWavPath,
    const std::string& outputWavPath,
    const DenoiseConfig& config
) {
    WavData wav;
    if (!readPcm16Wav(inputWavPath, wav) || wav.samples.empty()) {
        return -1;
    }

    const float nr = std::max(0.0f, std::min(1.0f, config.noiseReduction));
    const float clarity = std::max(0.0f, std::min(1.0f, config.speechClarity));
    const float sr = static_cast<float>(wav.sampleRate > 0 ? wav.sampleRate : 44100);

    // High-pass nhẹ (~85Hz) để giảm tiếng ù quạt/xe/máy móc tần số thấp
    const float hpFc = 85.0f;
    const float dt = 1.0f / sr;
    const float rc = 1.0f / (2.0f * 3.14159265f * hpFc);
    const float hpAlpha = rc / (rc + dt);

    // Low-pass mềm để giảm nhiễu rít tần số cao khi mức lọc ồn cao
    const float lpFc = 7800.0f - nr * 2200.0f;
    const float lpAlpha = (2.0f * 3.14159265f * lpFc * dt) / (2.0f * 3.14159265f * lpFc * dt + 1.0f);

    // Gate/floor động theo biên độ ngắn hạn để giảm tiếng ồn nền/tiếng vang nhỏ
    const float noiseFloorThreshold = 0.012f + nr * 0.045f;
    float env = 0.0f;
    float prevRaw = 0.0f;
    float prevHp = 0.0f;
    float prevLp = 0.0f;

    std::vector<float> out(wav.samples.size(), 0.0f);

    for (size_t i = 0; i < wav.samples.size(); ++i) {
        const float dry = static_cast<float>(wav.samples[i]) / 32768.0f;
        const float absVal = std::fabs(dry);

        // Theo dõi bao tín hiệu nhanh/chậm
        const float coeff = (absVal > env) ? 0.08f : 0.0025f;
        env = env + coeff * (absVal - env);

        // Lọc thông cao cắt ù nền
        const float hp = hpAlpha * (prevHp + dry - prevRaw);
        prevRaw = dry;
        prevHp = hp;

        // Lọc thông thấp làm mượt nhiễu
        const float lp = prevLp + lpAlpha * (hp - prevLp);
        prevLp = lp;

        // Hệ số giảm nhiễu nền khi tín hiệu nằm gần ngưỡng ồn nền
        float gain = 1.0f;
        if (env < noiseFloorThreshold) {
            const float ratio = env / std::max(1e-5f, noiseFloorThreshold);
            const float suppression = std::pow(std::max(0.0f, ratio), 0.6f);
            gain = (1.0f - nr) + nr * suppression;
        }

        // Tăng nhẹ độ rõ dải giọng nói
        const float clarityBoost = 1.0f + clarity * 0.22f;
        const float wet = std::max(-1.0f, std::min(1.0f, lp * gain * clarityBoost));

        // Hòa trộn theo mức lọc ồn (nr)
        out[i] = dry * (1.0f - nr * 0.85f) + wet * (nr * 0.85f + 0.15f);
    }

    if (!writePcm16Wav(outputWavPath, wav.sampleRate, wav.channels, out)) {
        return -1;
    }

    return modelLoaded_ ? 2 : 1;
}

}  // namespace nghiastudio::ai
