#pragma once

#include <cstdint>
#include <fstream>
#include <mutex>
#include <string>

namespace nghiastudio::audio {

class SafeWavWriter {
public:
    SafeWavWriter() = default;
    ~SafeWavWriter();

    bool open(const std::string& filePath, int sampleRate, int channels, int bitsPerSample);
    bool appendPcm16(const int16_t* samples, size_t sampleCount);
    bool flushHeader();
    void close();
    bool isOpen() const;
    uint32_t dataBytesWritten() const;

private:
    void writeHeaderInternal(uint32_t dataSize);

    mutable std::mutex mutex_;
    std::fstream stream_;
    std::string filePath_;
    int sampleRate_ = 44100;
    int channels_ = 1;
    int bitsPerSample_ = 16;
    uint32_t dataBytes_ = 0;
    bool open_ = false;
};

}  // namespace nghiastudio::audio
