#pragma once

#include <cstdint>
#include <string>

namespace nghiastudio::ai {

struct DenoiseConfig {
    float noiseReduction = 0.75f;
    float speechClarity = 0.65f;
    std::string modelPath;
};

class OfflineDenoiser {
public:
    OfflineDenoiser() = default;
    bool loadModel(const std::string& modelPath);
    bool isModelLoaded() const { return modelLoaded_; }
    int processWavFile(
        const std::string& inputWavPath,
        const std::string& outputWavPath,
        const DenoiseConfig& config
    );

private:
    bool modelLoaded_ = false;
    std::string loadedModelPath_;
};

}  // namespace nghiastudio::ai
