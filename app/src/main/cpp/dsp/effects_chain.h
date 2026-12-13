#pragma once

#include <string>

namespace nghiastudio::dsp {

struct DspChainConfig {
    bool enabled = true;
    float eqAmount = 0.60f;        // 0.0 -> 1.0 (cân bằng dải trầm/trung/cao cho giọng)
    float compressorAmount = 0.55f; // 0.0 -> 1.0 (nén dải động giúp giọng đều)
    float deEsserAmount = 0.50f;    // 0.0 -> 1.0 (giảm chói phụ âm rít cao)
    float limiterCeiling = 0.92f;   // 0.5 -> 0.99 (ngưỡng chặn đỉnh an toàn)
};

class EffectsChain {
public:
    static bool processWavFile(
        const std::string& inputWavPath,
        const std::string& outputWavPath,
        const DspChainConfig& config
    );
};

}  // namespace nghiastudio::dsp
