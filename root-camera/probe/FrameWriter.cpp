#include "FrameWriter.h"

#include <system/graphics.h>
#include <ui/GraphicBufferMapper.h>
#include <ui/Rect.h>

#include <array>
#include <cstdio>
#include <cstring>
#include <vector>

namespace guise::camera::probe {
using android::GraphicBufferMapper;
using android::Rect;

constexpr uint32_t kWriteOften = GRALLOC_USAGE_SW_WRITE_OFTEN;
constexpr std::array<std::array<uint8_t, 3>, 8> kRgbBars{{
    {255, 255, 255}, {255, 255, 0}, {0, 255, 255}, {0, 255, 0},
    {255, 0, 255}, {255, 0, 0}, {0, 0, 255}, {0, 0, 0},
}};

struct RawCalibration {
    uint8_t cfa = 3;
    int32_t white = 1023;
    std::array<int32_t, 4> black{64, 64, 64, 64};
};

class FrameSampler {
public:
    FrameSampler(FrameView frame, uint32_t width, uint32_t height)
        : frame_(frame), columns_(width, -1), rows_(height, -1) {
        const bool useWidth = width * frame.height <= height * frame.width;
        const uint32_t fittedWidth = useWidth ? width : height * frame.width / frame.height;
        const uint32_t fittedHeight = useWidth ? width * frame.height / frame.width : height;
        if (fittedWidth == 0 || fittedHeight == 0) return;
        const uint32_t left = (width - fittedWidth) / 2;
        const uint32_t top = (height - fittedHeight) / 2;
        for (uint32_t i = 0; i < fittedWidth; ++i) columns_[left + i] = i * frame.width / fittedWidth;
        for (uint32_t i = 0; i < fittedHeight; ++i) rows_[top + i] = i * frame.height / fittedHeight;
    }

    const uint8_t* at(size_t column, size_t row) const {
        static constexpr uint8_t black[4]{};
        const int32_t x = columns_[column];
        const int32_t y = rows_[row];
        if (x < 0 || y < 0) return black;
        return frame_.rgba + 4 * (static_cast<size_t>(y) * frame_.width + x);
    }

private:
    FrameView frame_;
    std::vector<int32_t> columns_;
    std::vector<int32_t> rows_;
};

void writeSourceYuv(const FrameSampler& source, size_t width, size_t height,
                    const android_ycbcr& planes) {
    for (size_t row = 0; row < height; ++row) {
        auto* y = static_cast<uint8_t*>(planes.y) + row * planes.ystride;
        for (size_t col = 0; col < width; ++col) {
            const uint8_t* rgb = source.at(col, row);
            y[col] = ((66 * rgb[0] + 129 * rgb[1] + 25 * rgb[2] + 128) >> 8) + 16;
        }
    }
    for (size_t row = 0; row < height / 2; ++row) {
        auto* cb = static_cast<uint8_t*>(planes.cb) + row * planes.cstride;
        auto* cr = static_cast<uint8_t*>(planes.cr) + row * planes.cstride;
        for (size_t col = 0; col < width / 2; ++col) {
            const uint8_t* rgb = source.at(col * 2, row * 2);
            cb[col * planes.chroma_step] = ((-38 * rgb[0] - 74 * rgb[1] + 112 * rgb[2] + 128) >> 8) + 128;
            cr[col * planes.chroma_step] = ((112 * rgb[0] - 94 * rgb[1] - 18 * rgb[2] + 128) >> 8) + 128;
        }
    }
}

bool drawYuv(buffer_handle_t handle, FrameView frame) {
    auto& mapper = GraphicBufferMapper::get();
    uint64_t width = 0;
    uint64_t height = 0;
    if (mapper.getWidth(handle, &width) != 0 || mapper.getHeight(handle, &height) != 0 ||
            width == 0 || height == 0 || width > 8192 || height > 8192) {
        return false;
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
    if (frame.rgba != nullptr) {
        writeSourceYuv(FrameSampler(frame, width, height), width, height, planes);
        return mapper.unlock(handle) == 0;
    }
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
    return mapper.unlock(handle) == 0;
}

bool drawRaw(buffer_handle_t handle, uint32_t width, uint32_t height, FrameView frame) {
    if (width == 0 || height == 0 || width > 8192 || height > 8192) return false;
    const RawCalibration calibration;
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
    if (frame.rgba != nullptr) {
        const FrameSampler source(frame, width, height);
        for (uint32_t row = 0; row < height; ++row) {
            auto* out = reinterpret_cast<uint16_t*>(static_cast<uint8_t*>(pixels) + row * rowBytes);
            for (uint32_t col = 0; col < width; ++col) {
                const size_t position = ((row & 1) << 1) | (col & 1);
                const int color = source.at(col, row)[pattern[position]];
                const int black = calibration.black[position];
                out[col] = static_cast<uint16_t>(black + color * (calibration.white - black) / 255);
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
}  // namespace guise::camera::probe
