#include "FrameSource.h"

#include <android/log.h>

#include <atomic>
#include <cerrno>
#include <cstring>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

namespace guise::camera::probe {
namespace {

constexpr char kSource[] = "/system/lib64/drm/frames.gvc";
constexpr size_t kHeaderSize = 28;
constexpr uint64_t kMaxBytes = 128ULL * 1024 * 1024;
constexpr uint32_t kMaxSide = 1920;

template <typename T>
T readField(const uint8_t* bytes, size_t offset) {
    T field{};
    std::memcpy(&field, bytes + offset, sizeof(field));
    return field;
}

class Frames {
public:
    Frames() {
        const int fd = open(kSource, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
        if (fd < 0) {
            if (errno != ENOENT) report("Cannot open the configured frame source");
            return;
        }
        struct stat info{};
        if (fstat(fd, &info) != 0 || !S_ISREG(info.st_mode) || info.st_uid != 0 ||
                (info.st_mode & (S_IWGRP | S_IWOTH)) != 0 || info.st_size < 0 ||
                static_cast<uint64_t>(info.st_size) < kHeaderSize ||
                static_cast<uint64_t>(info.st_size) > kMaxBytes) {
            close(fd);
            report("Invalid frame source permissions or size");
            return;
        }

        size_ = static_cast<size_t>(info.st_size);
        void* mapping = mmap(nullptr, size_, PROT_READ, MAP_PRIVATE, fd, 0);
        close(fd);
        if (mapping == MAP_FAILED) {
            report("Cannot map the configured frame source");
            return;
        }
        const auto* bytes = static_cast<const uint8_t*>(mapping);
        const uint32_t version = readField<uint32_t>(bytes, 4);
        width_ = readField<uint32_t>(bytes, 8);
        height_ = readField<uint32_t>(bytes, 12);
        count_ = readField<uint32_t>(bytes, 16);
        frameNs_ = readField<uint64_t>(bytes, 20);
        if (std::memcmp(bytes, "GVCF", 4) != 0 || version != 1 || count_ == 0 ||
                width_ == 0 || width_ > kMaxSide || height_ == 0 || height_ > kMaxSide ||
                frameNs_ < 10'000'000 || frameNs_ > 1'000'000'000) {
            munmap(mapping, size_);
            report("Invalid frame source header");
            return;
        }
        frameBytes_ = static_cast<size_t>(width_) * height_ * 4;
        if (static_cast<uint64_t>(count_) * frameBytes_ != size_ - kHeaderSize) {
            munmap(mapping, size_);
            report("Incomplete frame source");
            return;
        }

        mapping_ = mapping;
        frames_ = bytes + kHeaderSize;
        __android_log_print(ANDROID_LOG_INFO, "GuiseRootCamProbe", "Frame source %ux%u, %u frames",
                            width_, height_, count_);
    }

    ~Frames() {
        if (mapping_ != nullptr) munmap(mapping_, size_);
    }

    FrameView at(int64_t timestamp) {
        if (frames_ == nullptr) return {};
        int64_t start = 0;
        if (firstTimestamp_.compare_exchange_strong(start, timestamp)) start = timestamp;
        const uint64_t elapsed = timestamp >= start ? static_cast<uint64_t>(timestamp - start) : 0;
        const size_t index = (elapsed / frameNs_) % count_;
        return {frames_ + index * frameBytes_, width_, height_};
    }

private:
    static void report(const char* message) {
        __android_log_write(ANDROID_LOG_WARN, "GuiseRootCamProbe", message);
    }

    void* mapping_ = nullptr;
    const uint8_t* frames_ = nullptr;
    size_t size_ = 0;
    size_t frameBytes_ = 0;
    uint32_t width_ = 0;
    uint32_t height_ = 0;
    uint32_t count_ = 0;
    uint64_t frameNs_ = 0;
    std::atomic<int64_t> firstTimestamp_{0};
};

}  // namespace

FrameView frameAt(int64_t timestamp) {
    static Frames frames;
    return frames.at(timestamp);
}

}  // namespace guise::camera::probe
