#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace nghiastudio::ai {

struct DenoiseConfig {
    float noiseReduction = 0.75f;  // 0.0 -> 1.0 (khử ồn quạt, xe, máy móc, vang nhẹ)
    float speechClarity = 0.65f;    // 0.0 -> 1.0 (làm rõ dải giọng nói)
    std::string modelPath;          // Đường dẫn mô hình ONNX (nếu có)
};

class OfflineDenoiser {
public:
    OfflineDenoiser() = default;

    // Trả về true nếu đã nạp tệp mô hình ONNX hợp lệ trên máy
    bool loadModel(const std::string& modelPath);
    bool isModelLoaded() const { return modelLoaded_; }

    // Xử lý tệp WAV PCM 16-bit mono đầu vào -> xuất tệp WAV PCM 16-bit mono đầu ra
    // Trả về mã trạng thái:
    //  1: Thành công (chế độ C++ DSP khử ồn/làm rõ giọng ngoại tuyến)
    //  2: Thành công (đã kiểm tra tệp mô hình ONNX + chạy pipeline lọc ồn)
    // -1: Lỗi đọc/ghi tệp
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
