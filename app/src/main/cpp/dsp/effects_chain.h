#pragma once

#include <string>

namespace nghiastudio::dsp {

struct DspChainConfig {
    bool enabled = true;
    float eqAmount = 0.60f;
    float compressorAmount = 0.55f;
    float deEsserAmount = 0.50f;
    float limiterCeiling = 0.92f;
    bool buzzEnabled = false;
    float buzzAmount = 0.60f;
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
