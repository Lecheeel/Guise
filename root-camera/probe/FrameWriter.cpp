#include "FrameWriter.h"
#include "FrameSampler.h"
#include "GpuYuvWriter.h"
#include "JpegEncoder.h"

#include <hardware/camera3.h>
#include <system/graphics.h>
#include <ui/GraphicBufferMapper.h>
#include <ui/Rect.h>

#include <algorithm>
#include <array>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <vector>

namespace guise::camera::probe {
using android::GraphicBufferMapper;
using android::Rect;

constexpr uint32_t kWriteOften = GRALLOC_USAGE_SW_WRITE_OFTEN;

static FrameRotation sensorRotation(FrameView frame, uint32_t width, uint32_t height,
                                    int sensorOrientation) {
    // Imported portrait pixels are upright. A landscape sensor buffer must
    // counter the rotation that the camera consumer applies in portrait mode.
    if (frame.height <= frame.width || height >= width) return FrameRotation::None;
    switch (sensorOrientation) {
        case 90: return FrameRotation::CounterClockwise;
        case 180: return FrameRotation::HalfTurn;
        case 270: return FrameRotation::Clockwise;
        default: return FrameRotation::None;
    }
}

void writeSourceYuv(const FrameSampler& source, bool nv21, size_t width, size_t height,
                    const android_ycbcr& planes) {
    if (nv21) {
        source.writeNv21Luma(static_cast<uint8_t*>(planes.y), width, height, planes.ystride);
    } else {
        for (size_t row = 0; row < height; ++row) {
            auto* y = static_cast<uint8_t*>(planes.y) + row * planes.ystride;
            for (size_t col = 0; col < width; ++col) {
                const auto rgb = source.rgb(col, row);
                y[col] = ((66 * rgb[0] + 129 * rgb[1] + 25 * rgb[2] + 128) >> 8) + 16;
            }
        }
    }
    for (size_t row = 0; row < height / 2; ++row) {
        auto* cb = static_cast<uint8_t*>(planes.cb) + row * planes.cstride;
        auto* cr = static_cast<uint8_t*>(planes.cr) + row * planes.cstride;
        for (size_t col = 0; col < width / 2; ++col) {
            if (nv21) {
                const auto yuv = source.nv21(col * 2, row * 2);
                cb[col * planes.chroma_step] = yuv[1];
                cr[col * planes.chroma_step] = yuv[2];
            } else {
                const auto rgb = source.rgb(col * 2, row * 2);
                cb[col * planes.chroma_step] = ((-38 * rgb[0] - 74 * rgb[1] + 112 * rgb[2] + 128) >> 8) + 128;
                cr[col * planes.chroma_step] = ((112 * rgb[0] - 94 * rgb[1] - 18 * rgb[2] + 128) >> 8) + 128;
            }
        }
    }
}

struct ScaledNv21 {
    FrameView frame;
    size_t width;
    size_t height;
    FrameRotation rotation;
    std::vector<uint8_t> pixels;
};

static void writeBars(size_t width, size_t height, const android_ycbcr& planes);

static std::shared_ptr<const ScaledNv21> scaledNv21(
        FrameView frame, size_t width, size_t height, FrameRotation rotation, bool* reused) {
    static std::mutex lock;
    static std::array<std::shared_ptr<const ScaledNv21>, 4> cache;
    static size_t next = 0;
    {
        std::lock_guard guard(lock);
        for (const auto& entry : cache) {
            if (entry && entry->frame.data == frame.data && entry->frame.geometry == frame.geometry &&
                    entry->width == width && entry->height == height && entry->rotation == rotation) {
                if (reused != nullptr) *reused = true;
                return entry;
            }
        }
    }
    const size_t luma = width * height;
    auto result = std::make_shared<ScaledNv21>(ScaledNv21{
        frame, width, height, rotation, std::vector<uint8_t>(luma + luma / 2),
    });
    auto* data = result->pixels.data();
    android_ycbcr planes{};
    planes.y = data;
    planes.cr = data + luma;
    planes.cb = data + luma + 1;
    planes.ystride = planes.cstride = width;
    planes.chroma_step = 2;
    if (frame.data != nullptr) {
        writeSourceYuv(FrameSampler(frame, width, height, rotation), frame.nv21, width, height, planes);
    } else {
        writeBars(width, height, planes);
    }
    {
        std::lock_guard guard(lock);
        cache[next] = result;
        next = (next + 1) % cache.size();
    }
    return result;
}

static void copyNv21(const ScaledNv21& source, const android_ycbcr& planes) {
    const size_t width = source.width;
    const size_t height = source.height;
    const auto* input = source.pixels.data();
    for (size_t row = 0; row < height; ++row) {
        std::memcpy(static_cast<uint8_t*>(planes.y) + row * planes.ystride, input + row * width, width);
    }
    input += width * height;
    const bool interleaved = planes.chroma_step == 2 &&
        reinterpret_cast<uintptr_t>(planes.cb) == reinterpret_cast<uintptr_t>(planes.cr) + 1;
    for (size_t row = 0; row < height / 2; ++row) {
        auto* cb = static_cast<uint8_t*>(planes.cb) + row * planes.cstride;
        auto* cr = static_cast<uint8_t*>(planes.cr) + row * planes.cstride;
        const auto* chroma = input + row * width;
        if (interleaved) {
            std::memcpy(cr, chroma, width);
        } else {
            for (size_t column = 0; column < width / 2; ++column) {
                cr[column * planes.chroma_step] = chroma[column * 2];
                cb[column * planes.chroma_step] = chroma[column * 2 + 1];
            }
        }
    }
}

bool drawYuv(const buffer_handle_t* handleSlot, FrameView frame, int sensorOrientation, bool* reused,
             bool allowGpu, bool reportError) {
    const auto handle = *handleSlot;
    auto& mapper = GraphicBufferMapper::get();
    uint64_t width = 0;
    uint64_t height = 0;
    if (mapper.getWidth(handle, &width) != 0 || mapper.getHeight(handle, &height) != 0 ||
            width == 0 || height == 0 || width > 8192 || height > 8192) {
        return false;
    }
    uint64_t modifier = 0;
    constexpr uint64_t kQualcommCompressed = 0x0500000000000001;
    constexpr uint32_t kNv12Fourcc = 0x3231564e;
    if (allowGpu && mapper.getPixelFormatModifier(handle, &modifier) == 0 && modifier == kQualcommCompressed) {
        uint32_t fourcc = 0;
        if ((width % 2) != 0 || (height % 2) != 0 ||
                mapper.getPixelFormatFourCC(handle, &fourcc) != 0 || fourcc != kNv12Fourcc) return false;
        const auto rotation = sensorRotation(frame, width, height, sensorOrientation);
        if (width * height <= 1920 * 1080) {
            const auto source = scaledNv21(frame, width, height, rotation, reused);
            return drawGpuYuv(handleSlot, source->pixels.data(), width, height, reportError);
        }
        const size_t luma = width * height;
        std::vector<uint8_t> pixels(luma + luma / 2);
        android_ycbcr planes{};
        planes.y = pixels.data();
        planes.cr = pixels.data() + luma;
        planes.cb = pixels.data() + luma + 1;
        planes.ystride = planes.cstride = width;
        planes.chroma_step = 2;
        if (frame.data != nullptr) {
            writeSourceYuv(FrameSampler(frame, width, height, rotation), frame.nv21, width, height, planes);
        } else {
            writeBars(width, height, planes);
        }
        return drawGpuYuv(handleSlot, pixels.data(), width, height, reportError);
    }
    android_ycbcr planes{};
    const auto result = mapper.lockYCbCr(handle, kWriteOften, Rect(width, height), &planes);
    if (result != 0) {
        std::printf("lockYCbCr %llux%llu failed: %d\n",
                    static_cast<unsigned long long>(width),
                    static_cast<unsigned long long>(height), result);
        return false;
    }
    if (!planes.y || !planes.cb || !planes.cr || planes.ystride < width ||
            planes.chroma_step == 0 || planes.chroma_step > 2 ||
            planes.cstride < (width / 2) * planes.chroma_step) {
        mapper.unlock(handle);
        return false;
    }
    if (frame.data != nullptr) {
        const auto rotation = sensorRotation(frame, width, height, sensorOrientation);
        if (frame.nv21 && width % 2 == 0 && height % 2 == 0 && width * height <= 1920 * 1080) {
            copyNv21(*scaledNv21(frame, width, height, rotation, reused), planes);
        } else {
            writeSourceYuv(FrameSampler(frame, width, height, rotation), frame.nv21, width, height, planes);
        }
        return mapper.unlock(handle) == 0;
    }
    writeBars(width, height, planes);
    return mapper.unlock(handle) == 0;
}

static void writeBars(size_t width, size_t height, const android_ycbcr& planes) {
    constexpr std::array<uint8_t, 8> y{235, 210, 170, 145, 106, 81, 41, 16};
    constexpr std::array<uint8_t, 8> cb{128, 16, 166, 54, 202, 90, 240, 128};
    constexpr std::array<uint8_t, 8> cr{128, 146, 16, 34, 222, 240, 110, 128};
    for (size_t row = 0; row < height; ++row) {
        auto* dest = static_cast<uint8_t*>(planes.y) + row * planes.ystride;
        for (size_t band = 0; band < y.size(); ++band) {
            size_t start = band * width / y.size();
            size_t end = (band + 1) * width / y.size();
            std::memset(dest + start, y[band], end - start);
        }
    }
    for (size_t row = 0; row < height / 2; ++row) {
        auto* dstCb = static_cast<uint8_t*>(planes.cb) + row * planes.cstride;
        auto* dstCr = static_cast<uint8_t*>(planes.cr) + row * planes.cstride;
        for (size_t col = 0; col < width / 2; ++col) {
            size_t band = col * 2 * cb.size() / width;
            dstCb[col * planes.chroma_step] = cb[band];
            dstCr[col * planes.chroma_step] = cr[band];
        }
    }
}

bool drawRaw(buffer_handle_t handle, uint32_t width, uint32_t height,
             const RawCalibration& calibration, FrameView frame, int sensorOrientation) {
    if (width == 0 || height == 0 || width > 8192 || height > 8192) return false;
    auto& mapper = GraphicBufferMapper::get();
    void* pixels = nullptr;
    int32_t pixelBytes = -1;
    int32_t rowBytes = -1;
    const auto result = mapper.lock(handle, kWriteOften, Rect(width, height),
                                    &pixels, &pixelBytes, &rowBytes);
    if (result != 0) {
        std::printf("RAW lock %ux%u failed: %d\n", width, height, result);
        return false;
    }
    if (!pixels || pixelBytes != 2 || rowBytes <= 0 ||
            static_cast<uint32_t>(rowBytes) < width * 2) {
        std::printf("RAW layout %ux%u pixelBytes=%d rowBytes=%d\n",
                    width, height, pixelBytes, rowBytes);
        mapper.unlock(handle);
        return false;
    }
    constexpr std::array<std::array<int, 4>, 4> order{{
        {0, 1, 1, 2}, {1, 0, 2, 1}, {1, 2, 0, 1}, {2, 1, 1, 0},
    }};
    if (calibration.cfa >= order.size()) {
        mapper.unlock(handle);
        return false;
    }
    const auto& pattern = order[calibration.cfa];
    if (frame.data != nullptr) {
        const FrameSampler source(frame, width, height, sensorRotation(frame, width, height, sensorOrientation));
        std::array<std::array<uint16_t, 256>, 4> levels;
        for (size_t phase = 0; phase < levels.size(); ++phase) {
            const int black = calibration.black[phase];
            for (int color = 0; color < 256; ++color) {
                levels[phase][color] = static_cast<uint16_t>(black + color * (calibration.white - black) / 255);
            }
        }
        std::vector<uint8_t> repeated(width);
        for (uint32_t col = 1; col < width; ++col) repeated[col] = source.sameSourceColumn(col, col - 1);
        for (uint32_t row = 0; row < height; ++row) {
            auto* out = reinterpret_cast<uint16_t*>(static_cast<uint8_t*>(pixels) + row * rowBytes);
            // Bayer rows of the same parity can share a previously rendered source row.
            if (row >= 2 && source.sameSourceRow(row, row - 2)) {
                std::memcpy(out, reinterpret_cast<uint8_t*>(out) - 2 * rowBytes, width * sizeof(uint16_t));
                continue;
            }
            std::array<int, 3> rgb{};
            for (uint32_t col = 0; col < width; ++col) {
                const size_t position = ((row & 1) << 1) | (col & 1);
                if (!repeated[col]) rgb = source.rgb(col, row);
                out[col] = levels[position][rgb[pattern[position]]];
            }
        }
        return mapper.unlock(handle) == 0;
    }
    std::array<std::vector<uint16_t>, 2> rows{std::vector<uint16_t>(width),
                                               std::vector<uint16_t>(width)};
    for (uint32_t row = 0; row < rows.size(); ++row) {
        for (uint32_t col = 0; col < width; ++col) {
            const size_t position = (row << 1) | (col & 1);
            const size_t band = col * kRgbBars.size() / width;
            const int black = calibration.black[position];
            const int color = kRgbBars[band][pattern[position]];
            rows[row][col] = static_cast<uint16_t>(black + color * (calibration.white - black) / 255);
        }
    }
    for (uint32_t row = 0; row < height; ++row) {
        auto* out = static_cast<uint8_t*>(pixels) + row * rowBytes;
        std::memcpy(out, rows[row & 1].data(), width * sizeof(uint16_t));
    }
    return mapper.unlock(handle) == 0;
}

bool drawJpeg(buffer_handle_t handle, uint32_t width, uint32_t height, size_t bufferSize, FrameView frame) {
    auto& mapper = GraphicBufferMapper::get();
    uint64_t capacity = 0;
    if (mapper.getWidth(handle, &capacity) != 0 || capacity > INT32_MAX) return false;
    if (bufferSize > 0) capacity = std::min(capacity, bufferSize);
    if (capacity <= sizeof(camera3_jpeg_blob_t)) return false;

    const auto jpeg = encodeJpeg(frame, width, height);
    const size_t trailer = capacity - sizeof(camera3_jpeg_blob_t);
    if (jpeg.empty() || jpeg.size() > trailer) return false;
    void* data = nullptr;
    if (mapper.lock(handle, kWriteOften, Rect(static_cast<int32_t>(capacity), 1), &data) != 0) return false;
    auto* out = static_cast<uint8_t*>(data);
    std::memcpy(out, jpeg.data(), jpeg.size());
    const camera3_jpeg_blob_t marker{CAMERA3_JPEG_BLOB_ID, static_cast<uint32_t>(jpeg.size())};
    std::memcpy(out + trailer, &marker, sizeof(marker));
    return mapper.unlock(handle) == 0;
}
}  // namespace guise::camera::probe
