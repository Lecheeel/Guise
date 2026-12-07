#include "FrameSource.h"
#include "LiveFrames.h"

#include <android/log.h>

#include <atomic>
#include <cerrno>
#include <cstring>
#include <fcntl.h>
#include <map>
#include <mutex>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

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
        return {frames_ + index * frameBytes_, width_, height_, false, {}};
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

class LiveFrames {
public:
    ~LiveFrames() {
        if (ring_ != nullptr) munmap(const_cast<GuiseFrameRing*>(ring_), sizeof(GuiseFrameRing) + capacity_);
    }

    FrameView at(int64_t timestamp) {
        std::lock_guard guard(lock_);
        const auto existing = deliveries_.find(timestamp);
        if (existing != deliveries_.end()) return existing->second;
        auto chosen = read(timestamp);
        if (chosen.data != nullptr) {
            deliveries_.emplace(timestamp, chosen);
            if (deliveries_.size() > 16) deliveries_.erase(deliveries_.begin());
        }
        return chosen;
    }

private:
    struct Settings {
        int media = 0;
        unsigned geometry = 0;
    };

    static const Settings& settings() {
        static const Settings options = [] {
            char package[256];
            unsigned int uid;
            Settings value;
            FILE* target = std::fopen(GUISE_TARGET_PATH, "re");
            if (target != nullptr) {
                std::fscanf(target, "%255s %u %d %u", package, &uid, &value.media, &value.geometry);
                std::fclose(target);
            }
            return value;
        }();
        return options;
    }

    bool openRing() {
        const int fd = open(GUISE_FRAME_RING_PATH, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
        if (fd < 0) return false;
        struct stat info{};
        const size_t capacity = settings().media == 2 ? GUISE_FRAME_HISTORY_BYTES :
                                GUISE_MAX_FRAME_SIDE * GUISE_MAX_FRAME_SIDE * 3 / 2;
        const size_t size = sizeof(GuiseFrameRing) + capacity;
        void* mapped = MAP_FAILED;
        if (fstat(fd, &info) == 0 && S_ISREG(info.st_mode) && info.st_uid == 0 &&
                (info.st_mode & (S_IWGRP | S_IWOTH)) == 0 &&
                info.st_size == static_cast<off_t>(size)) {
            mapped = mmap(nullptr, size, PROT_READ, MAP_SHARED, fd, 0);
        }
        close(fd);
        if (mapped == MAP_FAILED) return false;
        ring_ = static_cast<const GuiseFrameRing*>(mapped);
        capacity_ = capacity;
        return true;
    }

    FrameView read(int64_t timestamp) {
        if (settings().media == 0 || (ring_ == nullptr && !openRing())) return {};
        const bool video = settings().media == 2;
        for (int attempt = 0; attempt < 3; ++attempt) {
            const uint64_t next = __atomic_load_n(&ring_->next, __ATOMIC_ACQUIRE);
            const uint64_t first = __atomic_load_n(&ring_->first, __ATOMIC_ACQUIRE);
            if (first >= next || next - first > GUISE_FRAME_HISTORY_SLOTS) continue;
            for (uint64_t end = next; end > first; --end) {
                const uint64_t index = end - 1;
                const auto& entry = ring_->entries[index % GUISE_FRAME_HISTORY_SLOTS];
                const auto published = __atomic_load_n(&entry.published_ns, __ATOMIC_RELAXED);
                if (video && (published > timestamp || timestamp - published > GUISE_FRAME_HISTORY_NS)) continue;
                if (__atomic_load_n(&ring_->first, __ATOMIC_ACQUIRE) > index) break;
                if (current_.data != nullptr && currentIndex_ == index) return current_;
                const auto width = __atomic_load_n(&entry.width, __ATOMIC_RELAXED);
                const auto height = __atomic_load_n(&entry.height, __ATOMIC_RELAXED);
                const auto offset = __atomic_load_n(&entry.position, __ATOMIC_RELAXED) % capacity_;
                if (width == 0 || width > GUISE_MAX_FRAME_SIDE || width % 2 != 0 ||
                        height == 0 || height > GUISE_MAX_FRAME_SIDE || height % 2 != 0) break;
                const size_t bytes = static_cast<size_t>(width) * height * 3 / 2;
                if (bytes > capacity_ - offset) break;

                // ISP requests may retain a frame after its shared slot is recycled.
                auto pixels = std::make_shared<std::vector<uint8_t>>(bytes);
                std::memcpy(pixels->data(), reinterpret_cast<const uint8_t*>(ring_ + 1) + offset, bytes);
                __atomic_thread_fence(__ATOMIC_SEQ_CST);
                if (__atomic_load_n(&ring_->first, __ATOMIC_ACQUIRE) > index) break;
                if (current_.data == nullptr) {
                    __android_log_print(ANDROID_LOG_INFO, "GuiseRootCamProbe",
                                        "Received shared source %ux%u", width, height);
                }
                currentIndex_ = index;
                current_ = {pixels->data(), width, height, true, pixels, published, settings().geometry};
                return current_;
            }
        }
        return {};
    }

    std::mutex lock_;
    std::map<int64_t, FrameView> deliveries_;
    FrameView current_;
    const GuiseFrameRing* ring_ = nullptr;
    size_t capacity_ = 0;
    uint64_t currentIndex_ = 0;
};

}  // namespace

FrameView frameAt(int64_t timestamp) {
    static const bool localSession = access(GUISE_TARGET_PATH, R_OK) == 0;
    if (localSession) return liveFrameAt(timestamp);
    static Frames frames;
    return frames.at(timestamp);
}

FrameView liveFrameAt(int64_t timestamp) {
    static LiveFrames live;
    return live.at(timestamp);
}

}  // namespace guise::camera::probe
