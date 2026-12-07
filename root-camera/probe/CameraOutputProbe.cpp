#include "FrameWriter.h"
#include "LiveFrames.h"

#include <android/log.h>
#include <hardware/gralloc.h>
#include <system/camera_metadata.h>
#include <system/graphics.h>
#include <sys/system_properties.h>
#include <utils/String16.h>
#include <utils/String8.h>

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <map>
#include <mutex>
#include <optional>
#include <poll.h>
#include <string_view>
#include <time.h>
#include <unistd.h>

#define CAMERA1_INIT "_ZN7android13Camera2Client10initializeENS_2spINS_21CameraProviderManagerEEERKNS_7String8E"
#define CAMERA2_INIT "_ZN7android18CameraDeviceClient10initializeENS_2spINS_21CameraProviderManagerEEERKNS_7String8E"
#define DEVICE_INIT "_ZN7android13Camera3Device22initializeCommonLockedEv"
#define DEVICE_DTOR "_ZN7android13Camera3DeviceD2Ev"
#define DEVICE_CREATE "_ZN7android13Camera3Device12createStreamERKNSt3__16vectorINS_2spINS_7SurfaceEEENS1_9allocatorIS5_EEEEbjji19android_dataspace_tNS_7camera322camera_stream_rotationEPiRKNS_7String8ERKNS1_13unordered_setIiNS1_4hashIiEENS1_8equal_toIiEENS6_IiEEEEPNS2_IiSN_EEibbmlliiib"
#define STREAM_CTOR "_ZN7android7camera313Camera3StreamC2EiNS0_18camera_stream_typeEjjmi19android_dataspace_tNS0_22camera_stream_rotationERKNS_7String8ERKNSt3__113unordered_setIiNS8_4hashIiEENS8_8equal_toIiEENS8_9allocatorIiEEEEibllbii"
#define STREAM_DTOR "_ZN7android7camera313Camera3StreamD2Ev"
#define GET_STREAM_USAGE "_ZNK7android7camera313Camera3Stream8getUsageEv"
#define SET_STREAM_USAGE "_ZN7android7camera313Camera3Stream8setUsageEm"
#define RETURN_OUTPUT "_ZN7android7camera319Camera3OutputStream25returnBufferCheckedLockedERKNS0_20camera_stream_bufferEllbiRKNSt3__16vectorImNS5_9allocatorImEEEEPNS_2spINS_5FenceEEE"

namespace {
using android::String16;
using android::String8;
using guise::camera::probe::RawCalibration;
using guise::camera::probe::drawJpeg;
using guise::camera::probe::drawRaw;
using guise::camera::probe::drawYuv;
using guise::camera::probe::frameAt;

constexpr const char* kTag = "GuiseRootCamProbe";
constexpr char16_t kPackage[] = u"com.android.camera";
constexpr const char* kEnable = "debug.guise.camera.root_probe";
constexpr char kFingerprint[] = "Redmi/rubens/rubens:14/UP1A.231005.007/OS2.0.10.0.ULNCNXM:user/release-keys";
constexpr char kStarFingerprint[] = "Xiaomi/star/star:14/UKQ1.240624.001/OS2.0.7.0.UKACNXM:user/release-keys";
constexpr const char* kGetPackage = "_ZNK7android13CameraService11BasicClient14getPackageNameEv";
constexpr const char* kGetUid = "_ZNK7android13CameraService11BasicClient12getClientUidEv";
constexpr const char* kGetId = "_ZNK7android13Camera3Device5getIdEv";
constexpr const char* kDeviceInfo = "_ZNK7android13Camera3Device4infoEv";
constexpr const char* kPhysicalInfo = "_ZNK7android13Camera3Device12infoPhysicalERKNS_7String8E";
constexpr const char* kFindMetadata = "_ZNK7android14CameraMetadata4findEj";
constexpr const char* kStreamCast = "_ZN7android7camera313Camera3Stream4castEPNS0_13camera_streamE";

enum class ClientApi { None, Camera1, Camera2 };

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
    ClientApi api;
    int sensorOrientation;
    std::optional<RawCalibration> raw;
};

std::mutex trackingLock;
std::map<const void*, ClientApi> devices;
std::map<void*, StreamInfo> streams;
thread_local ClientApi connectingTarget = ClientApi::None;

struct StreamContext {
    const void* device;
    ClientApi api;
};
thread_local StreamContext creatingStream{nullptr, ClientApi::None};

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
    static const bool localSession = access(GUISE_TARGET_PATH, R_OK) == 0;
    if (localSession) return true;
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
    const auto* property = __system_property_find(kEnable);
    if (property == nullptr) return false;
    bool active = false;
    __system_property_read_callback(property, [](void* cookie, const char*, const char* value,
                                                  uint32_t) {
        *static_cast<bool*>(cookie) = value[0] == '1' && value[1] == '\0';
    }, &active);
    return active;
}

bool starFirmware() {
    static const bool matches = [] {
        const auto* fingerprint = __system_property_find("ro.build.fingerprint");
        if (fingerprint == nullptr) return false;
        bool matches = false;
        __system_property_read_callback(fingerprint, [](void* cookie, const char*, const char* value, uint32_t) {
            *static_cast<bool*>(cookie) = std::strcmp(value, kStarFingerprint) == 0;
        }, &matches);
        return matches;
    }();
    return matches;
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
    if (std::strcmp(target.package, "*") == 0) return !name.empty();
    const size_t length = std::strlen(target.package);
    if (name.size() != length) return false;
    for (size_t i = 0; i < length; ++i) {
        if (name[i] != static_cast<unsigned char>(target.package[i])) return false;
    }
    static const auto getUid = next<uid_t (*)(const void*)>(kGetUid);
    return getUid(client) == target.uid;
}

ClientApi targetApi(const void* client, ClientApi api) {
    static const auto getPackage = next<String16 (*)(const void*)>(kGetPackage);
    return matchesTarget(getPackage(client), client) ? api : ClientApi::None;
}

const void* cameraInfo(const void* device, const String8& physicalId) {
    static const auto getId = next<const String8& (*)(const void*)>(kGetId);
    static const auto getInfo = next<const void* (*)(const void*)>(kDeviceInfo);
    static const auto getPhysicalInfo = next<const void* (*)(const void*, const String8&)>(kPhysicalInfo);
    const void* logical = getInfo(device);
    if (!physicalId.empty() && physicalId != getId(device)) {
        const void* metadata = getPhysicalInfo(device, physicalId);
        // The platform returns logical metadata when an explicit physical ID is unknown.
        return metadata == logical ? nullptr : metadata;
    }
    return logical;
}

int sensorOrientation(const void* metadata) {
    if (metadata == nullptr) return 0;
    static const auto find = next<camera_metadata_ro_entry_t (*)(const void*, uint32_t)>(kFindMetadata);
    const auto orientation = find(metadata, ANDROID_SENSOR_ORIENTATION);
    return orientation.count == 1 && orientation.type == TYPE_INT32 ? orientation.data.i32[0] : 0;
}

std::optional<RawCalibration> rawCalibration(const void* metadata) {
    if (metadata == nullptr) return std::nullopt;
    static const auto find = next<camera_metadata_ro_entry_t (*)(const void*, uint32_t)>(kFindMetadata);
    const auto cfa = find(metadata, ANDROID_SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
    const auto white = find(metadata, ANDROID_SENSOR_INFO_WHITE_LEVEL);
    const auto black = find(metadata, ANDROID_SENSOR_BLACK_LEVEL_PATTERN);
    if (cfa.count != 1 || cfa.type != TYPE_BYTE ||
            cfa.data.u8[0] > ANDROID_SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR ||
            white.count != 1 || white.type != TYPE_INT32 || white.data.i32[0] > UINT16_MAX ||
            black.count != 4 || black.type != TYPE_INT32) {
        return std::nullopt;
    }
    RawCalibration value{cfa.data.u8[0], white.data.i32[0], {}};
    std::copy_n(black.data.i32, value.black.size(), value.black.begin());
    for (const int32_t level : value.black) {
        if (level < 0 || level >= value.white) return std::nullopt;
    }
    return value;
}

bool waitReleaseFence(int fd) {
    if (fd < 0) return true;
    pollfd ready{fd, POLLIN, 0};
    return poll(&ready, 1, 40) == 1 && (ready.revents & POLLIN) != 0;
}

int64_t monotonicMicros() {
    timespec now{};
    clock_gettime(CLOCK_MONOTONIC, &now);
    return static_cast<int64_t>(now.tv_sec) * 1000000 + now.tv_nsec / 1000;
}

bool traceEveryOutput() {
    static const bool trace = [] {
        char value[PROP_VALUE_MAX]{};
        return __system_property_get("debug.guise.camera.timing", value) == 1 && value[0] == '1';
    }();
    return trace;
}

}  // namespace

__attribute__((constructor))
static void recordLoad() {
    __android_log_print(ANDROID_LOG_INFO, kTag, "CameraService output diagnostic (uid=%u)", getuid());
}

// On this arm64 ABI the by-value, non-trivial sp<CameraProviderManager> is passed
// indirectly. Forward its caller-owned storage without acquiring another reference.
using ClientInit = int (*)(void*, void*, const String8&);
static int initializeClient(ClientInit original, ClientApi api, void* client,
                            void* provider, const String8& tags) {
    const auto previous = connectingTarget;
    // On the pinned K50 build, CameraService::Client places BasicClient after
    // the Camera1 binder base. CameraDeviceClient puts BasicClient first.
    constexpr size_t kCamera1BasicClientOffset = 0x20;
    const auto* basic = static_cast<const char*>(client) +
                        (api == ClientApi::Camera1 ? kCamera1BasicClientOffset : 0);
    connectingTarget = targetApi(basic, api);
    const int result = original(client, provider, tags);
    connectingTarget = previous;
    return result;
}

extern "C" int initializeCamera1(void* client, void* provider, const String8& tags) asm(CAMERA1_INIT);
int initializeCamera1(void* client, void* provider, const String8& tags) {
    static const auto original = next<ClientInit>(CAMERA1_INIT);
    return initializeClient(original, ClientApi::Camera1, client, provider, tags);
}

extern "C" int initializeCamera2(void* client, void* provider, const String8& tags) asm(CAMERA2_INIT);
int initializeCamera2(void* client, void* provider, const String8& tags) {
    static const auto original = next<ClientInit>(CAMERA2_INIT);
    return initializeClient(original, ClientApi::Camera2, client, provider, tags);
}

extern "C" int initializeDevice(void* device) asm(DEVICE_INIT);
int initializeDevice(void* device) {
    static const auto original = next<decltype(&initializeDevice)>(DEVICE_INIT);
    const int result = original(device);
    if (result == 0 && connectingTarget != ClientApi::None) {
        std::lock_guard lock(trackingLock);
        devices.insert_or_assign(device, connectingTarget);
    }
    return result;
}

extern "C" void destroyDevice(void* device, const void* vtt) asm(DEVICE_DTOR);
void destroyDevice(void* device, const void* vtt) {
    static const auto original = next<decltype(&destroyDevice)>(DEVICE_DTOR);
    {
        std::lock_guard lock(trackingLock);
        devices.erase(device);
    }
    // The base destructor uses the caller's virtual table table for virtual bases.
    original(device, vtt);
}

extern "C" int createOutputStreams(void* device, const void* surfaces, bool deferred,
        uint32_t width, uint32_t height, int format, int dataSpace, int rotation, int* id,
        const String8& physicalId, const void* pixelModes, void* surfaceIds, int setId,
        bool shared, bool multiResolution, uint64_t usage, int64_t dynamicRange, int64_t useCase,
        int timestampBase, int mirrorMode, int colorSpace, bool readoutTimestamp) asm(DEVICE_CREATE);
int createOutputStreams(void* device, const void* surfaces, bool deferred,
        uint32_t width, uint32_t height, int format, int dataSpace, int rotation, int* id,
        const String8& physicalId, const void* pixelModes, void* surfaceIds, int setId,
        bool shared, bool multiResolution, uint64_t usage, int64_t dynamicRange, int64_t useCase,
        int timestampBase, int mirrorMode, int colorSpace, bool readoutTimestamp) {
    static const auto original = next<decltype(&createOutputStreams)>(DEVICE_CREATE);
    ClientApi api = ClientApi::None;
    {
        std::lock_guard lock(trackingLock);
        const auto owner = devices.find(device);
        if (owner != devices.end()) api = owner->second;
    }
    const auto previous = creatingStream;
    creatingStream = {device, api};
    const int result = original(device, surfaces, deferred, width, height, format, dataSpace, rotation,
            id, physicalId, pixelModes, surfaceIds, setId, shared, multiResolution, usage,
            dynamicRange, useCase, timestampBase, mirrorMode, colorSpace, readoutTimestamp);
    creatingStream = previous;
    return result;
}

extern "C" void constructStream(void* self, const void* vtt, int id, int type, uint32_t width,
        uint32_t height, size_t maxSize, int format, int dataSpace, int rotation,
        const String8& physicalId, const void* pixelModes, int setId, bool multiResolution,
        long dynamicRange, long useCase, bool monitor, int timestampBase, int mirrorMode)
    asm(STREAM_CTOR);
void constructStream(void* self, const void* vtt, int id, int type, uint32_t width,
        uint32_t height, size_t maxSize, int format, int dataSpace, int rotation,
        const String8& physicalId, const void* pixelModes, int setId, bool multiResolution,
        long dynamicRange, long useCase, bool monitor, int timestampBase, int mirrorMode) {
    static const auto original = next<decltype(&constructStream)>(STREAM_CTOR);
    original(self, vtt, id, type, width, height, maxSize, format, dataSpace, rotation, physicalId,
             pixelModes, setId, multiResolution, dynamicRange, useCase, monitor,
             timestampBase, mirrorMode);
    const auto [device, api] = creatingStream;
    if (api == ClientApi::None || type != 0) return;
    std::optional<RawCalibration> raw;
    static const auto getId = next<const String8& (*)(const void*)>(kGetId);
    const auto& cameraId = physicalId.empty() ? getId(device) : physicalId;
    const void* metadata = cameraInfo(device, physicalId);
    const int orientation = sensorOrientation(metadata);
    if (format == HAL_PIXEL_FORMAT_RAW16) raw = rawCalibration(metadata);
    std::lock_guard lock(trackingLock);
    streams.insert_or_assign(self, StreamInfo{id, width, height, format, dataSpace, maxSize, 0, api, orientation, raw});
    __android_log_print(ANDROID_LOG_INFO, kTag, "Track API%d camera=%s stream=%d %ux%u fmt=%d cfa=%d orientation=%d",
                        static_cast<int>(api), cameraId.c_str(), id, width, height, format,
                        raw ? raw->cfa : -1, orientation);
}

extern "C" void destroyStream(void* self, const void* vtt) asm(STREAM_DTOR);
void destroyStream(void* self, const void* vtt) {
    static const auto original = next<decltype(&destroyStream)>(STREAM_DTOR);
    {
        std::lock_guard lock(trackingLock);
        streams.erase(self);
    }
    original(self, vtt);
}

static bool needsLinearPreview(void* self, uint64_t usage) {
    if ((usage & GRALLOC_USAGE_HW_VIDEO_ENCODER) != 0 || !starFirmware() || !enabled()) return false;
    std::lock_guard lock(trackingLock);
    const auto stream = streams.find(self);
    return stream != streams.end() && stream->second.format == HAL_PIXEL_FORMAT_IMPLEMENTATION_DEFINED;
}

static constexpr uint64_t kQualcommAllocateUbwc = 1ULL << 28;

extern "C" uint64_t getStreamUsage(void* self) asm(GET_STREAM_USAGE);
uint64_t getStreamUsage(void* self) {
    static const auto original = next<decltype(&getStreamUsage)>(GET_STREAM_USAGE);
    const auto usage = original(self);
    // The consumer read flag requests a CPU-readable preview layout from CamX.
    return needsLinearPreview(self, usage) ? usage | GRALLOC_USAGE_SW_READ_OFTEN : usage;
}

extern "C" void setStreamUsage(void* self, uint64_t usage) asm(SET_STREAM_USAGE);
void setStreamUsage(void* self, uint64_t usage) {
    static const auto original = next<decltype(&setStreamUsage)>(SET_STREAM_USAGE);
    if (needsLinearPreview(self, usage)) {
        usage = (usage & ~kQualcommAllocateUbwc) | GRALLOC_USAGE_SW_WRITE_OFTEN;
    }
    original(self, usage);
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
            std::lock_guard lock(trackingLock);
            const auto stream = streams.find(findStream(buffer.stream));
            if (stream != streams.end()) {
                info = stream->second;
                ++stream->second.completed;
                known = true;
            }
        }
        if (known) {
            // Camera1's callback processor can create explicit YV12/NV21 streams.
            // Camera2 on K50 also labels proprietary ISP tuning as YV12.
            const bool probeActive = enabled();
            const bool yuv = info.format == HAL_PIXEL_FORMAT_IMPLEMENTATION_DEFINED ||
                info.format == HAL_PIXEL_FORMAT_YCbCr_420_888 ||
                (info.api == ClientApi::Camera1 && (info.format == HAL_PIXEL_FORMAT_YV12 ||
                 info.format == HAL_PIXEL_FORMAT_YCrCb_420_SP));
            const bool jpeg = info.format == HAL_PIXEL_FORMAT_BLOB &&
                (info.dataSpace == HAL_DATASPACE_JFIF || info.dataSpace == HAL_DATASPACE_V0_JFIF);
            bool rendered = false;
            if (probeActive && (yuv || jpeg || info.raw)) {
                const bool sample = traceEveryOutput();
                const auto begin = sample ? monotonicMicros() : 0;
                const bool ready = waitReleaseFence(buffer.releaseFence);
                const auto fenceEnd = sample ? monotonicMicros() : 0;
                const auto frame = ready ? frameAt(timestamp) : guise::camera::probe::FrameView{};
                const auto sourceEnd = sample ? monotonicMicros() : 0;
                bool reused = false;
                if (ready) {
                    if (yuv) {
                        rendered = drawYuv(buffer.handle, frame, info.sensorOrientation, &reused,
                                           starFirmware(), info.completed < 3);
                    } else if (info.raw) {
                        rendered = drawRaw(*buffer.handle, info.width, info.height, *info.raw, frame,
                                           info.sensorOrientation);
                        if (info.completed <= 8 && frame.publishedNs > 0) {
                            __android_log_print(ANDROID_LOG_INFO, kTag,
                                    "RAW capture=%lld source=%lld rendered=%d",
                                    static_cast<long long>(timestamp),
                                    static_cast<long long>(frame.publishedNs), rendered);
                        }
                    } else {
                        rendered = drawJpeg(*buffer.handle, info.width, info.height, info.maxSize, frame);
                    }
                }
                if (sample) {
                    const auto end = monotonicMicros();
                    __android_log_print(ANDROID_LOG_INFO, kTag,
                            "Timing id=%d fmt=%d %ux%u fence_us=%lld source_us=%lld write_us=%lld reused=%d rendered=%d",
                            info.id, info.format, info.width, info.height,
                            static_cast<long long>(fenceEnd - begin),
                            static_cast<long long>(sourceEnd - fenceEnd),
                            static_cast<long long>(end - sourceEnd), reused, rendered);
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
