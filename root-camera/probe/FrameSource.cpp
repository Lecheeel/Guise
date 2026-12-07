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
    FrameView at(int64_t timestamp) {
        std::lock_guard guard(lock_);
        const auto existing = deliveries_.find(timestamp);
        if (existing != deliveries_.end()) return existing->second;
        // Static sessions publish a single file. Video uses the same BOOTTIME clock as K50 capture.
        auto chosen = isVideo() ? FrameView{} : read(GUISE_LIVE_FRAME_PATH);
        if (isVideo() && timestamp > 0) {
            const auto capture = timestamp / GUISE_FRAME_INTERVAL_NS;
            for (int64_t slot = capture; slot >= 0 && capture - slot < GUISE_FRAME_HISTORY_SLOTS; --slot) {
                char path[64];
                guise_history_path(path, sizeof(path), slot);
                auto candidate = read(path);
                if (candidate.publishedNs > 0 && candidate.publishedNs <= timestamp &&
                        candidate.publishedNs / GUISE_FRAME_INTERVAL_NS == slot) {
                    chosen = std::move(candidate);
                    break;
                }
            }
        }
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

    static bool isVideo() { return settings().media == 2; }

    FrameView read(const char* path) {
        const int fd = open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
        FrameView frame;
        if (fd >= 0) {
            struct stat info{};
            if (fstat(fd, &info) == 0 && S_ISREG(info.st_mode) && info.st_uid == 0 &&
                    !(info.st_mode & (S_IWGRP | S_IWOTH)) && info.st_size >= 0 &&
                    static_cast<uint64_t>(info.st_size) <= kMaxBytes) {
                frame = (info.st_ino == inode_ && info.st_dev == device_) ? current_ : map(fd, info);
            }
            close(fd);
        }
        return frame;
    }

    FrameView map(int fd, const struct stat& info) {
        GuisePublishedFrameHeader packet{};
        const auto& header = packet.frame;
        if (pread(fd, &packet, sizeof(packet), 0) != sizeof(packet) ||
                std::memcmp(header.magic, GUISE_LIVE_FRAME_MAGIC, 4) != 0 ||
                header.width == 0 || header.width > kMaxSide || header.width % 2 != 0 ||
                header.height == 0 || header.height > kMaxSide || header.height % 2 != 0 ||
                packet.published_ns < 0) return {};
        const size_t size = sizeof(packet) + static_cast<size_t>(header.width) * header.height * 3 / 2;
        if (size != static_cast<size_t>(info.st_size)) return {};
        void* page = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
        if (page == MAP_FAILED) return {};
        auto mapping = std::shared_ptr<void>(page, [size](void* data) { munmap(data, size); });
        if (current_.data == nullptr) {
            __android_log_print(ANDROID_LOG_INFO, "GuiseRootCamProbe", "Received live source %ux%u",
                                header.width, header.height);
        }
        current_ = {static_cast<const uint8_t*>(page) + sizeof(packet), header.width, header.height,
                    true, mapping, packet.published_ns, settings().geometry};
        inode_ = info.st_ino;
        device_ = info.st_dev;
        return current_;
    }

    std::mutex lock_;
    std::map<int64_t, FrameView> deliveries_;
    FrameView current_;
    ino_t inode_ = 0;
    dev_t device_ = 0;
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
