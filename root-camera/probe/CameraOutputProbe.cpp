#include "FrameWriter.h"
#include "LiveFrames.h"

#include <android/log.h>
#include <binder/Status.h>
#include <system/graphics.h>
#include <sys/system_properties.h>
#include <utils/String16.h>

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <mutex>
#include <poll.h>
#include <string_view>
#include <map>
#include <unistd.h>

#define CLIENT_CREATE "_ZN7android18CameraDeviceClient12createStreamERKNS_8hardware7camera26params19OutputConfigurationEPi"
#define STREAM_CTOR "_ZN7android7camera313Camera3StreamC2EiNS0_18camera_stream_typeEjjmi19android_dataspace_tNS0_22camera_stream_rotationERKNS_7String8ERKNSt3__113unordered_setIiNS8_4hashIiEENS8_8equal_toIiEENS8_9allocatorIiEEEEibllbii"
#define STREAM_DTOR "_ZN7android7camera313Camera3StreamD2Ev"
#define RETURN_OUTPUT "_ZN7android7camera319Camera3OutputStream25returnBufferCheckedLockedERKNS0_20camera_stream_bufferEllbiRKNSt3__16vectorImNS5_9allocatorImEEEEPNS_2spINS_5FenceEEE"

namespace android::hardware::camera2::params {
class OutputConfiguration;
}

namespace {
using android::String16;
using android::binder::Status;
using android::hardware::camera2::params::OutputConfiguration;
using guise::camera::probe::drawJpeg;
using guise::camera::probe::drawRaw;
using guise::camera::probe::drawYuv;
using guise::camera::probe::frameAt;

constexpr const char* kTag = "GuiseRootCamProbe";
constexpr char16_t kPackage[] = u"com.android.camera";
constexpr const char* kEnable = "debug.guise.camera.root_probe";
constexpr char kFingerprint[] = "Redmi/rubens/rubens:14/UP1A.231005.007/OS2.0.10.0.ULNCNXM:user/release-keys";
constexpr const char* kGetPackage = "_ZNK7android13CameraService11BasicClient14getPackageNameEv";
constexpr const char* kGetUid = "_ZNK7android13CameraService11BasicClient12getClientUidEv";
constexpr const char* kStreamCast = "_ZN7android7camera313Camera3Stream4castEPNS0_13camera_streamE";

struct StreamBuffer {
    void* stream;
    const buffer_handle_t* handle;
    int status;
    int acquireFence;
    int releaseFence;
};
struct StreamInfo {
    int32_t id;
    uint32_t width;
    uint32_t height;
    int32_t format;
    int32_t dataSpace;
    size_t maxSize;
    uint32_t completed;
};

std::mutex streamsLock;
std::map<void*, StreamInfo> streams;
thread_local bool creatingTargetStream = false;

template <typename Function>
Function next(const char* name) {
    auto call = reinterpret_cast<Function>(dlsym(RTLD_NEXT, name));
    if (call == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "Unavailable platform export: %s", name);
        std::abort();
    }
    return call;
}

bool enabled() {
    static const bool supported = [] {
        const auto* fingerprint = __system_property_find("ro.build.fingerprint");
        if (fingerprint == nullptr) return false;
        bool matches = false;
        __system_property_read_callback(fingerprint, [](void* cookie, const char*, const char* value,
                                                        uint32_t) {
            *static_cast<bool*>(cookie) = std::strcmp(value, kFingerprint) == 0;
        }, &matches);
        return matches;
    }();
    if (!supported) return false;
    static const bool localSession = access(GUISE_TARGET_PATH, R_OK) == 0;
    if (localSession) return true;
    const auto* property = __system_property_find(kEnable);
    if (property == nullptr) return false;
    bool active = false;
    __system_property_read_callback(property, [](void* cookie, const char*, const char* value,
                                                  uint32_t) {
        *static_cast<bool*>(cookie) = value[0] == '1' && value[1] == '\0';
    }, &active);
    return active;
}

bool matchesTarget(const String16& package, const void* client) {
    const std::u16string_view name(package.string(), package.size());
    static const auto target = [] {
        struct Target {
            char package[256];
            unsigned int uid;
            bool present;
        } entry{};
        FILE* file = std::fopen(GUISE_TARGET_PATH, "re");
        if (file != nullptr) {
            entry.present = std::fscanf(file, "%255s %u", entry.package, &entry.uid) == 2;
            std::fclose(file);
        }
        return entry;
    }();
    if (!target.present) return name == kPackage;
    const size_t length = std::strlen(target.package);
    if (name.size() != length) return false;
    for (size_t i = 0; i < length; ++i) {
        if (name[i] != static_cast<unsigned char>(target.package[i])) return false;
    }
    static const auto getUid = next<uid_t (*)(const void*)>(kGetUid);
    return getUid(client) == target.uid;
}

bool waitReleaseFence(int fd) {
    if (fd < 0) return true;
    pollfd ready{fd, POLLIN, 0};
    return poll(&ready, 1, 40) == 1 && (ready.revents & POLLIN) != 0;
}

struct Scope {
    explicit Scope(bool active) : previous(creatingTargetStream) {
        creatingTargetStream = active;
    }
    ~Scope() { creatingTargetStream = previous; }
    bool previous;
};
}  // namespace

__attribute__((constructor))
static void recordLoad() {
    __android_log_print(ANDROID_LOG_INFO, kTag, "CameraService output diagnostic (uid=%u)", getuid());
}

Status createStream(void* client, const OutputConfiguration& config, int32_t* id)
    asm(CLIENT_CREATE);
Status createStream(void* client, const OutputConfiguration& config, int32_t* id) {
    static const auto original = next<decltype(&createStream)>(CLIENT_CREATE);
    static const auto getPackage = next<String16 (*)(const void*)>(kGetPackage);
    const auto package = getPackage(client);
    const Scope target(matchesTarget(package, client));
    return original(client, config, id);
}

extern "C" void constructStream(void* self, const void* vtt, int id, int type, uint32_t width,
        uint32_t height, size_t maxSize, int format, int dataSpace, int rotation,
        const void* physicalId, const void* pixelModes, int setId, bool multiResolution,
        long dynamicRange, long useCase, bool monitor, int timestampBase, int mirrorMode)
    asm(STREAM_CTOR);
void constructStream(void* self, const void* vtt, int id, int type, uint32_t width,
        uint32_t height, size_t maxSize, int format, int dataSpace, int rotation,
        const void* physicalId, const void* pixelModes, int setId, bool multiResolution,
        long dynamicRange, long useCase, bool monitor, int timestampBase, int mirrorMode) {
    static const auto original = next<decltype(&constructStream)>(STREAM_CTOR);
    original(self, vtt, id, type, width, height, maxSize, format, dataSpace, rotation, physicalId,
             pixelModes, setId, multiResolution, dynamicRange, useCase, monitor,
             timestampBase, mirrorMode);
    std::lock_guard lock(streamsLock);
    streams.erase(self);
    if (creatingTargetStream && type == 0) {
        streams.emplace(self, StreamInfo{id, width, height, format, dataSpace, maxSize, 0});
        __android_log_print(ANDROID_LOG_INFO, kTag, "Track camera stream id=%d %ux%u fmt=%d",
                            id, width, height, format);
    }
}

extern "C" void destroyStream(void* self, const void* vtt) asm(STREAM_DTOR);
void destroyStream(void* self, const void* vtt) {
    static const auto original = next<decltype(&destroyStream)>(STREAM_DTOR);
    {
        std::lock_guard lock(streamsLock);
        streams.erase(self);
    }
    original(self, vtt);
}

extern "C" int returnOutput(void* self, const StreamBuffer& buffer, int64_t timestamp,
        int64_t readoutTimestamp, bool output, int32_t transform, const void* surfaceIds,
        void* releaseFenceOut) asm(RETURN_OUTPUT);
int returnOutput(void* self, const StreamBuffer& buffer, int64_t timestamp,
        int64_t readoutTimestamp, bool output, int32_t transform, const void* surfaceIds,
        void* releaseFenceOut) {
    static const auto original = next<decltype(&returnOutput)>(RETURN_OUTPUT);
    static const auto findStream = next<void* (*)(void*)>(kStreamCast);
    StreamInfo info{};
    bool known = false;
    if (output && buffer.stream != nullptr && buffer.handle != nullptr && *buffer.handle != nullptr &&
            buffer.status == 0 && timestamp > 0) {
        {
            std::lock_guard lock(streamsLock);
            const auto stream = streams.find(findStream(buffer.stream));
            if (stream != streams.end()) {
                info = stream->second;
                ++stream->second.completed;
                known = true;
            }
        }
        if (known) {
            // K50 declares private ISP tuning buffers as YV12. Leave this format and
            // any unrecognized formats on the original output path.
            const bool probeActive = enabled();
            bool rendered = false;
            if (probeActive && waitReleaseFence(buffer.releaseFence)) {
                if (info.format == HAL_PIXEL_FORMAT_IMPLEMENTATION_DEFINED ||
                        info.format == HAL_PIXEL_FORMAT_YCbCr_420_888) {
                    rendered = drawYuv(*buffer.handle, frameAt(timestamp));
                }
                if (info.format == HAL_PIXEL_FORMAT_RAW16) {
                    rendered = drawRaw(*buffer.handle, info.width, info.height, frameAt(timestamp));
                }
                if (info.format == HAL_PIXEL_FORMAT_BLOB &&
                        (info.dataSpace == HAL_DATASPACE_JFIF || info.dataSpace == HAL_DATASPACE_V0_JFIF)) {
                    rendered = drawJpeg(*buffer.handle, info.width, info.height, info.maxSize, frameAt(timestamp));
                }
            }
            if (info.completed < 3) {
                __android_log_print(ANDROID_LOG_INFO, kTag, "Output id=%d fmt=%d active=%d rendered=%d",
                                    info.id, info.format, probeActive, rendered);
            }
        }
    }
    return original(self, buffer, timestamp, readoutTimestamp, output, transform, surfaceIds,
                    releaseFenceOut);
}
