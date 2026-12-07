#include "JpegEncoder.h"
#include "LiveFrames.h"

#include <android/log.h>
#include <cutils/native_handle.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <linux/dma-buf.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#include <cstring>
#include <map>
#include <mutex>

#define PARSE10 "_ZN5NSCam6ISPHal19ISPStreamController13parseRequestsERKN7android8hardware8hidl_vecIN6vendor8mediatek8hardware6camera6isphal4V1_010ISPRequestEEERNSt3__16vectorIN4mcam14CaptureRequestENSF_9allocatorISI_EEEERNSF_10shared_ptrINSH_19StreamConfigurationEEE"
#define PARSE11 "_ZN5NSCam6ISPHal19ISPStreamController17parseRequests_1_1ERKN7android8hardware8hidl_vecIN6vendor8mediatek8hardware6camera6isphal4V1_110ISPRequestEEERNSt3__16vectorIN4mcam14CaptureRequestENSF_9allocatorISI_EEEERNSF_10shared_ptrINSH_19StreamConfigurationEEE"
#define RESULT "_ZN5NSCam6ISPHal19ISPStreamController20processCaptureResultERKNSt3__16vectorIN4mcam13CaptureResultENS2_9allocatorIS5_EEEE"

namespace {
using namespace guise::camera::probe;
constexpr char kTag[] = "GuiseCameraISP";
constexpr int32_t kJpegStream = 101;
constexpr int32_t kRawReprocessStream = 102;
constexpr uint32_t kMaxBatch = 32;
constexpr size_t kMaxPending = 32;
constexpr int64_t kRequestLifetime = 12'000'000'000;

struct HidlVector {
    const uint8_t* data;
    uint32_t count;
};

struct Range {
    const uint8_t* first;
    const uint8_t* last;
    size_t count(size_t stride) const {
        const auto begin = reinterpret_cast<uintptr_t>(first);
        const auto end = reinterpret_cast<uintptr_t>(last);
        if (begin == 0 || end < begin || (end - begin) % stride != 0) return 0;
        const size_t length = (end - begin) / stride;
        return length <= kMaxBatch ? length : 0;
    }
};

template<typename T>
T field(const uint8_t* data, size_t offset) {
    T value{};
    std::memcpy(&value, data + offset, sizeof(value));
    return value;
}

template<typename T>
T vendorMethod(const char* name) {
    static void* library = dlopen("vendor.mediatek.hardware.camera.isphal@1.1-impl.so",
                                  RTLD_NOW | RTLD_NOLOAD);
    const auto method = library ? reinterpret_cast<T>(dlsym(library, name)) : nullptr;
    if (method == nullptr) __android_log_assert("method", kTag, "Missing ISP method %s", name);
    return method;
}

struct Target {
    unsigned int uid;
    int media;
    bool valid;
};

const Target& target() {
    static const auto value = [] {
        Target result{};
        FILE* file = std::fopen(GUISE_TARGET_PATH, "re");
        if (file != nullptr) {
            char package[256];
            result.valid = std::fscanf(file, "%255s %u %d", package, &result.uid, &result.media) == 3 &&
                           (std::strcmp(package, "com.android.camera") == 0 || std::strcmp(package, "*") == 0);
            std::fclose(file);
        }
        return result;
    }();
    return value;
}

struct Binder {
    void* (*thread)();
    uid_t (*uid)(void*);
    pid_t (*pid)(void*);
    const native_handle_t* (*handle)(const void*);
};

const Binder& binder() {
    static const auto value = [] {
        void* library = dlopen("libhidlbase.so", RTLD_NOW | RTLD_NOLOAD);
        if (library == nullptr) return Binder{};
        return Binder{
            reinterpret_cast<decltype(Binder::thread)>(dlsym(library, "_ZN7android8hardware14IPCThreadState4selfEv")),
            reinterpret_cast<decltype(Binder::uid)>(dlsym(library, "_ZNK7android8hardware14IPCThreadState13getCallingUidEv")),
            reinterpret_cast<decltype(Binder::pid)>(dlsym(library, "_ZNK7android8hardware14IPCThreadState13getCallingPidEv")),
            reinterpret_cast<decltype(Binder::handle)>(dlsym(library, "_ZNK7android8hardware11hidl_handle15getNativeHandleEv")),
        };
    }();
    return value;
}

int bufferFd(const uint8_t* handle) {
    const auto* native = binder().handle(handle);
    return native && native->version == sizeof(native_handle_t) &&
           native->numFds == 3 && native->numInts == 74 ? native->data[1] : -1;
}

int64_t bootTime() {
    timespec now{};
    if (clock_gettime(CLOCK_BOOTTIME, &now) != 0) return 0;
    return now.tv_sec * 1'000'000'000LL + now.tv_nsec;
}

class DmaBuffer {
public:
    DmaBuffer(int fd, bool writable)
        : fd_(fd), flags_(writable ? DMA_BUF_SYNC_RW : DMA_BUF_SYNC_READ) {
        if (fd < 0) return;
        const off_t size = lseek(fd, 0, SEEK_END);
        if (size < 80 || size > 64 * 1024 * 1024) return;
        const int flags = PROT_READ | (writable ? PROT_WRITE : 0);
        void* mapping = mmap(nullptr, size, flags, MAP_SHARED, fd, 0);
        if (mapping == MAP_FAILED) return;
        size_ = size;
        bytes_ = static_cast<uint8_t*>(mapping);
        active_ = sync(DMA_BUF_SYNC_START);
    }
    ~DmaBuffer() {
        if (active_) sync(DMA_BUF_SYNC_END);
        if (bytes_ != nullptr) munmap(bytes_, size_);
    }
    DmaBuffer(const DmaBuffer&) = delete;
    DmaBuffer& operator=(const DmaBuffer&) = delete;

    uint8_t* data() const { return active_ ? bytes_ : nullptr; }
    size_t size() const { return size_; }

private:
    bool sync(uint64_t operation) const {
        dma_buf_sync request{flags_ | operation};
        return TEMP_FAILURE_RETRY(ioctl(fd_, DMA_BUF_IOCTL_SYNC, &request)) == 0;
    }

    int fd_;
    uint64_t flags_;
    bool active_ = false;
    uint8_t* bytes_ = nullptr;
    size_t size_ = 0;
};

struct Shot {
    FrameView frame;
    int64_t time = 0;
    int32_t camera = -1;
};

// The ISP uses matching request numbers for its RAW and JPEG stages within a client process.
std::mutex requestsLock;
std::map<std::pair<pid_t, uint32_t>, Shot> shots;
struct JpegOutput {
    Shot shot;
    int fd;
};
std::map<std::pair<void*, uint32_t>, JpegOutput> outputs;

Shot sourceFor(const HidlVector& inputs, size_t stride, int64_t now) {
    if (inputs.data == nullptr || inputs.count == 0 || inputs.count > kMaxBatch) return {};
    // This firmware's ISP tuning buffer starts with the physical camera ID and hardware times.
    // Serialized HAL metadata also carries the capture timestamp used by CameraService.
    constexpr uint8_t timestampRecord[] = {
        0x22, 0x00, 0x01, 0xc0, 0x14, 0x00, 0x00, 0x00, 0xcd, 0x54,
        0x24, 0xab, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00,
    };
    Shot shot;
    for (uint32_t i = 0; i < inputs.count; ++i) {
        DmaBuffer input(bufferFd(inputs.data + i * stride + 24), false);
        const uint8_t* bytes = input.data();
        if (bytes == nullptr) continue;
        const int32_t camera = field<int32_t>(bytes, 4);
        if (camera != 0 && camera != 1 && camera != 3) continue;
        const size_t metadataEnd = std::min<size_t>(input.size(), 64 * 1024);
        for (size_t offset = 80; offset + sizeof(timestampRecord) + sizeof(int64_t) <= metadataEnd; ++offset) {
            if (std::memcmp(bytes + offset, timestampRecord, sizeof(timestampRecord)) != 0) continue;
            const auto timestamp = field<int64_t>(bytes, offset + sizeof(timestampRecord));
            if (timestamp <= 0 || timestamp > now || now - timestamp > kRequestLifetime ||
                    (shot.time != 0 && timestamp >= shot.time)) continue;
            shot = {liveFrameAt(timestamp), timestamp, camera};
            break;
        }
        if (shot.camera < 0 && target().media != 2) shot.camera = camera;
    }
    if (shot.time == 0 && target().media != 2) {
        shot.frame = liveFrameAt(0);
        shot.time = now;
    }
    return shot;
}

void forget(void* controller, uint32_t request) {
    std::lock_guard lock(requestsLock);
    const auto found = outputs.find({controller, request});
    if (found == outputs.end()) return;
    close(found->second.fd);
    outputs.erase(found);
}

void track(void* controller, const HidlVector& requests, size_t stride) {
    const auto& ipc = binder();
    if (!target().valid || !ipc.thread || !ipc.uid || !ipc.pid || !ipc.handle ||
            requests.data == nullptr || requests.count > kMaxBatch) return;
    void* caller = ipc.thread();
    if (!caller || ipc.uid(caller) != target().uid) return;
    const pid_t pid = ipc.pid(caller);
    if (pid <= 0) return;
    const auto now = bootTime();
    for (uint32_t i = 0; i < requests.count; ++i) {
        const auto* request = requests.data + i * 56;
        const auto number = field<uint32_t>(request, 0);
        const auto destinations = field<HidlVector>(request, 40);
        if (destinations.data == nullptr || destinations.count > kMaxBatch) continue;
        for (uint32_t j = 0; j < destinations.count; ++j) {
            const auto* output = destinations.data + j * stride;
            const auto stream = field<int32_t>(output, 0);
            if (stream != kRawReprocessStream && stream != kJpegStream) continue;
            auto shot = sourceFor(field<HidlVector>(request, 24), stride, now);
            std::lock_guard lock(requestsLock);
            const auto key = std::make_pair(pid, number);
            if (stream == kRawReprocessStream) {
                if (shots.size() >= kMaxPending) shots.erase(shots.begin());
                if (shot.camera >= 0) shots[key] = std::move(shot);
                continue;
            }
            const auto first = shots.find(key);
            if (first != shots.end()) {
                if (now - first->second.time <= kRequestLifetime && first->second.camera == shot.camera &&
                        (first->second.frame.data != nullptr || target().media == 0)) {
                    shot = std::move(first->second);
                }
                shots.erase(first);
            }
            if (shot.camera < 0 || (target().media != 0 && shot.frame.data == nullptr)) continue;
            const int fd = bufferFd(output + 8);
            if (fd < 0) continue;
            const int duplicate = fcntl(fd, F_DUPFD_CLOEXEC, 3);
            if (duplicate < 0) continue;
            auto existing = outputs.find({controller, number});
            if (existing != outputs.end()) {
                close(existing->second.fd);
                outputs.erase(existing);
            } else if (outputs.size() >= kMaxPending) {
                close(outputs.begin()->second.fd);
                outputs.erase(outputs.begin());
            }
            outputs.emplace(std::make_pair(controller, number), JpegOutput{std::move(shot), duplicate});
        }
    }
}

std::pair<uint32_t, uint32_t> jpegDimensions(const uint8_t* bytes, size_t size) {
    for (size_t offset = 2; offset + 4 <= size;) {
        if (bytes[offset++] != 0xff) break;
        while (offset < size && bytes[offset] == 0xff) ++offset;
        if (offset + 3 > size) break;
        const uint8_t marker = bytes[offset++];
        if (marker == 0xda || marker == 0xd9) break;
        const size_t segment = (bytes[offset] << 8) | bytes[offset + 1];
        if (segment < 2 || segment > size - offset) break;
        if (marker == 0xc0 || marker == 0xc1 || marker == 0xc2) {
            if (segment < 8) break;
            const uint32_t width = (bytes[offset + 5] << 8) | bytes[offset + 6];
            const uint32_t height = (bytes[offset + 3] << 8) | bytes[offset + 4];
            return {width, height};
        }
        offset += segment;
    }
    return {};
}

bool replaceJpeg(const JpegOutput& output) {
    DmaBuffer buffer(output.fd, true);
    auto* bytes = buffer.data();
    if (bytes == nullptr || bytes[0] != 0xff || bytes[1] != 0xd8) return false;
    constexpr size_t kFooterSize = 8;
    // Logical gralloc capacity may end before the page-padded DMA-BUF boundary.
    const size_t lower = buffer.size() > 65536 ? buffer.size() - 65536 : 0;
    for (size_t footer = buffer.size() - kFooterSize; footer > lower; --footer) {
        if (field<uint16_t>(bytes, footer) != 0x00ff) continue;
        const auto size = field<uint32_t>(bytes, footer + 4);
        if (size < 4 || size > footer || bytes[size - 2] != 0xff || bytes[size - 1] != 0xd9) continue;
        const auto [width, height] = jpegDimensions(bytes, size);
        if (width == 0 || height == 0) continue;
        FrameRotation rotation = FrameRotation::None;
        const bool front = output.shot.camera == 1;
        const auto& frame = output.shot.frame;
        // A portrait ISP JPEG is already in display coordinates.
        if (height > width && frame.height <= frame.width) {
            rotation = front ? FrameRotation::CounterClockwise : FrameRotation::Clockwise;
        }
        const auto encodeStart = bootTime();
        const auto jpeg = encodeJpeg(frame, width, height, rotation, front);
        const auto encodeUs = (bootTime() - encodeStart) / 1000;
        if (jpeg.empty() || jpeg.size() > footer) return false;
        std::memcpy(bytes, jpeg.data(), jpeg.size());
        const auto length = static_cast<uint32_t>(jpeg.size());
        std::memcpy(bytes + footer + 4, &length, sizeof(length));
        __android_log_print(ANDROID_LOG_INFO, kTag, "JPEG camera=%d %ux%u capture=%lld source=%lld encode_us=%lld",
                            output.shot.camera, width, height, static_cast<long long>(output.shot.time),
                            static_cast<long long>(output.shot.frame.publishedNs),
                            static_cast<long long>(encodeUs));
        return true;
    }
    return false;
}

void deliver(void* controller, uint32_t number) {
    JpegOutput pending{};
    {
        std::lock_guard lock(requestsLock);
        const auto found = outputs.find({controller, number});
        if (found == outputs.end()) return;
        pending = std::move(found->second);
        outputs.erase(found);
    }
    if (!replaceJpeg(pending)) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "Could not replace JPEG request %u", number);
    }
    close(pending.fd);
}

using Parse = int (*)(void*, const HidlVector&, void*, void*);
int parse(Parse original, void* self, const HidlVector& requests, void* result, void* config,
          size_t stride) {
    track(self, requests, stride);
    const int status = original(self, requests, result, config);
    if (status != 0 && requests.data != nullptr && requests.count <= kMaxBatch) {
        for (uint32_t i = 0; i < requests.count; ++i) {
            forget(self, field<uint32_t>(requests.data + i * 56, 0));
        }
    }
    return status;
}
}  // namespace

extern "C" int parse10(void*, const HidlVector&, void*, void*) asm(PARSE10);
int parse10(void* self, const HidlVector& requests, void* result, void* config) {
    static const auto original = vendorMethod<Parse>(PARSE10);
    return parse(original, self, requests, result, config, 48);
}

extern "C" int parse11(void*, const HidlVector&, void*, void*) asm(PARSE11);
int parse11(void* self, const HidlVector& requests, void* result, void* config) {
    static const auto original = vendorMethod<Parse>(PARSE11);
    return parse(original, self, requests, result, config, 72);
}

extern "C" void complete(void*, const Range&) asm(RESULT);
void complete(void* self, const Range& results) {
    static const auto original = vendorMethod<decltype(&complete)>(RESULT);
    constexpr size_t kResultStride = 248;
    constexpr size_t kBufferStride = 128;
    for (size_t i = 0; i < results.count(kResultStride); ++i) {
        const auto* result = results.first + i * kResultStride;
        if (result[56] == 0) continue;
        const auto buffers = field<Range>(result, 8);
        for (size_t j = 0; j < buffers.count(kBufferStride); ++j) {
            if (field<int32_t>(buffers.first + j * kBufferStride, 0) == kJpegStream) {
                deliver(self, field<uint32_t>(result, 0));
            }
        }
    }
    original(self, results);
}
