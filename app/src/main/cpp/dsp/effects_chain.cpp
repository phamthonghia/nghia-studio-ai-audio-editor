#include "effects_chain.h"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <fstream>
#include <vector>

namespace nghiastudio::dsp {

namespace {

struct WavBuf {
    int sampleRate = 44100;
    int channels = 1;
    int bitsPerSample = 16;
    std::vector<int16_t> samples;
};

struct Biquad {
    double b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0;
    double z1 = 0.0, z2 = 0.0;

    void setPeaking(double sr, double freq, double q, double gainDb) {
        const double a = std::pow(10.0, gainDb / 40.0);
        const double w0 = 2.0 * 3.14159265358979323846 * freq / sr;
        const double cosW0 = std::cos(w0);
        const double sinW0 = std::sin(w0);
        const double alpha = sinW0 / (2.0 * std::max(0.1, q));

        const double nb0 = 1.0 + alpha * a;
        const double nb1 = -2.0 * cosW0;
        const double nb2 = 1.0 - alpha * a;
        const double na0 = 1.0 + alpha / a;
        const double na1 = -2.0 * cosW0;
        const double na2 = 1.0 - alpha / a;

        b0 = nb0 / na0;
        b1 = nb1 / na0;
        b2 = nb2 / na0;
        a1 = na1 / na0;
        a2 = na2 / na0;
    }

    void setLowPass(double sr, double freq, double q) {
        const double w0 = 2.0 * 3.14159265358979323846 * freq / sr;
        const double cosW0 = std::cos(w0);
        const double sinW0 = std::sin(w0);
        const double alpha = sinW0 / (2.0 * std::max(0.1, q));

        const double nb0 = (1.0 - cosW0) * 0.5;
        const double nb1 = 1.0 - cosW0;
        const double nb2 = (1.0 - cosW0) * 0.5;
        const double na0 = 1.0 + alpha;
        const double na1 = -2.0 * cosW0;
        const double na2 = 1.0 - alpha;

        b0 = nb0 / na0;
        b1 = nb1 / na0;
        b2 = nb2 / na0;
        a1 = na1 / na0;
        a2 = na2 / na0;
    }

    float process(float in) {
        const double x = static_cast<double>(in);
        const double y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return static_cast<float>(y);
    }
};

uint16_t r16(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8);
}

uint32_t r32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

void w16(std::fstream& s, uint16_t v) {
    char b[2] = {static_cast<char>(v & 0xFF), static_cast<char>((v >> 8) & 0xFF)};
    s.write(b, 2);
}

void w32(std::fstream& s, uint32_t v) {
    char b[4] = {
        static_cast<char>(v & 0xFF),
        static_cast<char>((v >> 8) & 0xFF),
        static_cast<char>((v >> 16) & 0xFF),
        static_cast<char>((v >> 24) & 0xFF)
    };
    s.write(b, 4);
}

bool readWav(const std::string& path, WavBuf& out) {
    std::ifstream in(path, std::ios::binary | std::ios::ate);
    if (!in.is_open()) return false;
    const size_t sz = static_cast<size_t>(in.tellg());
    in.seekg(0, std::ios::beg);
    if (sz < 44) return false;

    std::vector<uint8_t> buf(sz);
    in.read(reinterpret_cast<char*>(buf.data()), static_cast<std::streamsize>(sz));
    if (!in.good() && !in.eof()) return false;
    if (std::string(reinterpret_cast<const char*>(buf.data()), 4) != "RIFF" ||
        std::string(reinterpret_cast<const char*>(buf.data() + 8), 4) != "WAVE") {
        return false;
    }

    size_t off = 12;
    uint32_t dataOff = 0, dataSz = 0;
    while (off + 8 <= sz) {
        std::string id(reinterpret_cast<const char*>(buf.data() + off), 4);
        uint32_t csz = r32(buf.data() + off + 4);
        if (id == "fmt " && off + 24 <= sz) {
            out.channels = r16(buf.data() + off + 10);
            out.sampleRate = static_cast<int>(r32(buf.data() + off + 12));
            out.bitsPerSample = r16(buf.data() + off + 22);
        } else if (id == "data") {
            dataOff = static_cast<uint32_t>(off + 8);
            dataSz = std::min(csz, static_cast<uint32_t>(sz - (off + 8)));
            break;
        }
        off += 8 + static_cast<size_t>(csz) + (csz % 2);
    }
    if (dataOff == 0 || dataSz == 0 || out.bitsPerSample != 16) return false;

    const size_t n = dataSz / 2;
    out.samples.resize(n);
    for (size_t i = 0; i < n; ++i) {
        out.samples[i] = static_cast<int16_t>(r16(buf.data() + dataOff + i * 2));
    }
    return true;
}

bool writeWav(const std::string& path, int sr, int ch, const std::vector<float>& samples) {
    std::fstream out(path, std::ios::binary | std::ios::out | std::ios::trunc);
    if (!out.is_open()) return false;

    const uint32_t n = static_cast<uint32_t>(samples.size());
    const uint32_t dataSz = n * 2;
    const uint16_t align = static_cast<uint16_t>(ch * 2);
    const uint32_t byteRate = static_cast<uint32_t>(sr) * align;

    out.write("RIFF", 4);
    w32(out, 36 + dataSz);
    out.write("WAVE", 4);
    out.write("fmt ", 4);
    w32(out, 16);
    w16(out, 1);
    w16(out, static_cast<uint16_t>(ch));
    w32(out, static_cast<uint32_t>(sr));
    w32(out, byteRate);
    w16(out, align);
    w16(out, 16);
    out.write("data", 4);
    w32(out, dataSz);

    for (size_t i = 0; i < n; ++i) {
        const float c = std::max(-1.0f, std::min(1.0f, samples[i]));
        const int16_t pcm = static_cast<int16_t>(std::lrintf(c * 32767.0f));
        w16(out, static_cast<uint16_t>(pcm));
    }
    out.flush();
    return out.good();
}

}  // namespace

bool EffectsChain::processWavFile(
    const std::string& inputWavPath,
    const std::string& outputWavPath,
    const DspChainConfig& config
) {
    WavBuf wav;
    if (!readWav(inputWavPath, wav) || wav.samples.empty()) return false;

    const float sr = static_cast<float>(wav.sampleRate > 0 ? wav.sampleRate : 44100);
    const float eqAmt = std::max(0.0f, std::min(1.0f, config.eqAmount));
    const float compAmt = std::max(0.0f, std::min(1.0f, config.compressorAmount));
    const float deEssAmt = std::max(0.0f, std::min(1.0f, config.deEsserAmount));
    const float ceiling = std::max(0.5f, std::min(0.99f, config.limiterCeiling));
    const float buzzAmt = std::max(0.0f, std::min(1.0f, config.buzzAmount));

    Biquad lowShelf, midPresence, highAir, sibilanceBand, buzzSmoothLp;
    lowShelf.setPeaking(sr, 130.0, 0.8, eqAmt * 2.5);
    midPresence.setPeaking(sr, 2800.0, 1.2, eqAmt * 4.0);
    highAir.setPeaking(sr, 7500.0, 1.0, eqAmt * 1.5 - deEssAmt * 2.0);
    sibilanceBand.setPeaking(sr, 6400.0, 2.2, 0.0);

    const double lpCutoff = std::max(3800.0, 10500.0 - static_cast<double>(buzzAmt) * 5500.0);
    buzzSmoothLp.setLowPass(sr, lpCutoff, 0.75);

    float compEnv = 0.0f;
    float sibilanceEnv = 0.0f;
    float floorEnv = 0.0f;
    std::vector<float> out(wav.samples.size(), 0.0f);

    const float threshold = 0.28f - compAmt * 0.14f;
    const float ratio = 1.5f + compAmt * 3.5f;
    const float makeupGain = 1.0f + compAmt * 0.22f;
    const float sibThreshold = 0.11f - deEssAmt * 0.08f;

    for (size_t i = 0; i < wav.samples.size(); ++i) {
        float x = static_cast<float>(wav.samples[i]) / 32768.0f;
        if (config.enabled) {
            x = lowShelf.process(x);
            x = midPresence.process(x);
            x = highAir.process(x);

            const float sibSample = std::fabs(sibilanceBand.process(x));
            const float sibCoeff = (sibSample > sibilanceEnv) ? 0.18f : 0.012f;
            sibilanceEnv = sibilanceEnv + sibCoeff * (sibSample - sibilanceEnv);
            if (deEssAmt > 0.01f && sibilanceEnv > sibThreshold) {
                const float excess = (sibilanceEnv - sibThreshold) / std::max(1e-4f, 1.0f - sibThreshold);
                const float atten = 1.0f - std::min(0.82f, excess * deEssAmt * 0.95f);
                x *= atten;
            }

            const float absX = std::fabs(x);
            const float compCoeff = (absX > compEnv) ? 0.05f : 0.003f;
            compEnv = compEnv + compCoeff * (absX - compEnv);
            float gain = makeupGain;
            if (compAmt > 0.01f && compEnv > threshold) {
                const float compressedEnv = threshold + (compEnv - threshold) / ratio;
                gain *= (compressedEnv / std::max(1e-5f, compEnv));
            }
            x *= gain;

            if (x > ceiling) {
                const float over = (x - ceiling) / std::max(1e-4f, 1.0f - ceiling);
                x = ceiling + (1.0f - ceiling) * std::tanh(over);
            } else if (x < -ceiling) {
                const float over = (-x - ceiling) / std::max(1e-4f, 1.0f - ceiling);
                x = -ceiling - (1.0f - ceiling) * std::tanh(over);
            }
            x = std::max(-ceiling, std::min(ceiling, x));
        }

        // Mục riêng: Giảm mè (làm mượt dải cao + hạ nền mè mè nhẹ trong khoảng lặng)
        if (config.buzzEnabled) {
            const float lpOut = buzzSmoothLp.process(x);
            const float blend = 0.35f + buzzAmt * 0.55f;
            x = x * (1.0f - blend) + lpOut * blend;

            const float mag = std::fabs(x);
            const float fCoeff = (mag > floorEnv) ? 0.04f : 0.004f;
            floorEnv = floorEnv + fCoeff * (mag - floorEnv);
            const float gateFloor = 0.015f + buzzAmt * 0.035f;
            if (floorEnv < gateFloor) {
                const float ratioFloor = floorEnv / std::max(1e-5f, gateFloor);
                const float attenFloor = (1.0f - buzzAmt * 0.75f) + (buzzAmt * 0.75f) * ratioFloor;
                x *= std::max(0.15f, std::min(1.0f, attenFloor));
            }
            x = std::max(-ceiling, std::min(ceiling, x));
        }

        out[i] = x;
    }

    return writeWav(outputWavPath, wav.sampleRate, wav.channels, out);
}

}  // namespace nghiastudio::dsp
