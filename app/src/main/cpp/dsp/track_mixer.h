#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace nghiastudio::dsp {

struct MixTrackClip {
    std::string pcmFilePath;      // Đường dẫn file raw PCM16 mono 44100Hz đã giải mã
    float gain = 1.0f;            // Hệ số âm lượng (0.0 -> 1.5)
    float startOffsetSec = 0.0f;  // Thời điểm bắt đầu đặt track trên timeline (giây)
    float trimStartSec = 0.0f;    // Cắt bỏ đầu clip (giây)
    float trimEndSec = 0.0f;      // Cắt bỏ cuối clip (giây)
    float fadeInSec = 0.0f;       // Fade in (giây)
    float fadeOutSec = 0.0f;      // Fade out (giây)
};

class MultiTrackMixer {
public:
    static bool mixToWav(
        const std::vector<MixTrackClip>& tracks,
        const std::string& outputWavPath,
        int sampleRate = 44100
    );
};

}  // namespace nghiastudio::dsp
