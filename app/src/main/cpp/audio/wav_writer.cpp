#include "wav_writer.h"

#include <cstring>

namespace nghiastudio::audio {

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
}  // namespace

SafeWavWriter::~SafeWavWriter() {
    close();
}

void SafeWavWriter::writeHeaderInternal(uint32_t dataSize) {
    const uint16_t audioFormat = 1;
    const uint16_t numChannels = static_cast<uint16_t>(channels_);
    const uint32_t sampleRate = static_cast<uint32_t>(sampleRate_);
    const uint16_t bitsPerSample = static_cast<uint16_t>(bitsPerSample_);
    const uint16_t blockAlign = static_cast<uint16_t>(numChannels * (bitsPerSample / 8));
    const uint32_t byteRate = sampleRate * blockAlign;
    const uint32_t riffChunkSize = 36 + dataSize;

    stream_.seekp(0, std::ios::beg);
    stream_.write("RIFF", 4);
    writeLe32(stream_, riffChunkSize);
    stream_.write("WAVE", 4);

    stream_.write("fmt ", 4);
    writeLe32(stream_, 16);
    writeLe16(stream_, audioFormat);
    writeLe16(stream_, numChannels);
    writeLe32(stream_, sampleRate);
    writeLe32(stream_, byteRate);
    writeLe16(stream_, blockAlign);
    writeLe16(stream_, bitsPerSample);

    stream_.write("data", 4);
    writeLe32(stream_, dataSize);
    stream_.seekp(0, std::ios::end);
}

bool SafeWavWriter::open(const std::string& filePath, int sampleRate, int channels, int bitsPerSample) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (open_) {
        close();
    }

    filePath_ = filePath;
    sampleRate_ = sampleRate;
    channels_ = channels;
    bitsPerSample_ = bitsPerSample;
    dataBytes_ = 0;

    stream_.open(filePath_, std::ios::binary | std::ios::in | std::ios::out | std::ios::trunc);
    if (!stream_.is_open()) {
        std::ofstream createFile(filePath_, std::ios::binary | std::ios::trunc);
        createFile.close();
        stream_.open(filePath_, std::ios::binary | std::ios::in | std::ios::out);
    }

    if (!stream_.is_open()) {
        open_ = false;
        return false;
    }

    open_ = true;
    writeHeaderInternal(0);
    stream_.flush();
    return true;
}

bool SafeWavWriter::appendPcm16(const int16_t* samples, size_t sampleCount) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!open_ || !stream_.is_open() || samples == nullptr || sampleCount == 0) {
        return false;
    }

    const size_t byteCount = sampleCount * sizeof(int16_t);
    stream_.write(reinterpret_cast<const char*>(samples), static_cast<std::streamsize>(byteCount));
    if (stream_.bad()) {
        return false;
    }

    dataBytes_ += static_cast<uint32_t>(byteCount);
    if ((dataBytes_ % (44100 * 2)) < byteCount) {
        writeHeaderInternal(dataBytes_);
        stream_.flush();
    }
    return true;
}

bool SafeWavWriter::flushHeader() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!open_ || !stream_.is_open()) {
        return false;
    }
    writeHeaderInternal(dataBytes_);
    stream_.flush();
    return true;
}

void SafeWavWriter::close() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!open_) {
        return;
    }
    if (stream_.is_open()) {
        writeHeaderInternal(dataBytes_);
        stream_.flush();
        stream_.close();
    }
    open_ = false;
}

bool SafeWavWriter::isOpen() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return open_;
}

uint32_t SafeWavWriter::dataBytesWritten() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return dataBytes_;
}

}  // namespace nghiastudio::audio
