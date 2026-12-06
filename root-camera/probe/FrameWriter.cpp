#include "FrameWriter.h"

#include <hardware/camera3.h>
#include <system/graphics.h>
#include <ui/GraphicBufferMapper.h>
#include <ui/Rect.h>

#include <algorithm>
#include <array>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <setjmp.h>
#include <jpeglib.h>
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

    std::array<int, 3> rgb(size_t column, size_t row) const {
        if (frame_.nv21) {
            const auto yuv = nv21(column, row);
            const int y = 298 * (yuv[0] - 16);
            const int u = yuv[1] - 128;
            const int v = yuv[2] - 128;
            const auto component = [](int value) { return std::clamp((value + 128) >> 8, 0, 255); };
            return {component(y + 409 * v), component(y - 100 * u - 208 * v), component(y + 516 * u)};
        }
        const int32_t x = columns_[column];
        const int32_t y = rows_[row];
        if (x < 0 || y < 0) return {};
        const uint8_t* rgb = frame_.data + 4 * (static_cast<size_t>(y) * frame_.width + x);
        return {rgb[0], rgb[1], rgb[2]};
    }

    std::array<int, 3> nv21(size_t column, size_t row) const {
        const int32_t x = columns_[column];
        const int32_t y = rows_[row];
        if (x < 0 || y < 0) return {16, 128, 128};
        const size_t stride = frame_.width;
        const uint8_t* uv = frame_.data + stride * frame_.height + stride * (y / 2) + (x & ~1);
        return {frame_.data[y * stride + x], uv[1], uv[0]};
    }

private:
    FrameView frame_;
    std::vector<int32_t> columns_;
    std::vector<int32_t> rows_;
};

void writeSourceYuv(const FrameSampler& source, bool nv21, size_t width, size_t height,
                    const android_ycbcr& planes) {
    for (size_t row = 0; row < height; ++row) {
        auto* y = static_cast<uint8_t*>(planes.y) + row * planes.ystride;
        for (size_t col = 0; col < width; ++col) {
            if (nv21) {
                y[col] = source.nv21(col, row)[0];
            } else {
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
    if (frame.data != nullptr) {
        writeSourceYuv(FrameSampler(frame, width, height), frame.nv21, width, height, planes);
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
    if (frame.data != nullptr) {
        const FrameSampler source(frame, width, height);
        for (uint32_t row = 0; row < height; ++row) {
            auto* out = reinterpret_cast<uint16_t*>(static_cast<uint8_t*>(pixels) + row * rowBytes);
            for (uint32_t col = 0; col < width; ++col) {
                const size_t position = ((row & 1) << 1) | (col & 1);
                const int color = source.rgb(col, row)[pattern[position]];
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

namespace {

struct JpegWork {
    jpeg_error_mgr errors;
    jmp_buf abort;
    jpeg_compress_struct compressor{};
    unsigned char* compressed = nullptr;
    unsigned long size = 0;

    ~JpegWork() {
        jpeg_destroy_compress(&compressor);
        std::free(compressed);
    }
};

}  // namespace

bool drawJpeg(buffer_handle_t handle, uint32_t width, uint32_t height, size_t bufferSize, FrameView frame) {
    if (width == 0 || height == 0 || width > 8192 || height > 8192) return false;
    auto& mapper = GraphicBufferMapper::get();
    uint64_t capacity = 0;
    if (mapper.getWidth(handle, &capacity) != 0 || capacity > INT32_MAX) return false;
    if (bufferSize > 0) capacity = std::min(capacity, bufferSize);
    if (capacity <= sizeof(camera3_jpeg_blob_t)) return false;

    auto work = std::make_unique<JpegWork>();
    auto& jpeg = work->compressor;
    auto error = [](j_common_ptr reason) {
        auto* work = reinterpret_cast<JpegWork*>(reason->err);
        longjmp(work->abort, 1);
    };
    std::vector<JSAMPLE> scanline(width * 3);
    auto source = frame.data == nullptr ? nullptr : std::make_unique<FrameSampler>(frame, width, height);
    jpeg.err = jpeg_std_error(&work->errors);
    work->errors.error_exit = error;
    if (setjmp(work->abort) != 0) return false;
    jpeg_create_compress(&jpeg);
    jpeg_mem_dest(&jpeg, &work->compressed, &work->size);
    jpeg.image_width = width;
    jpeg.image_height = height;
    jpeg.input_components = 3;
    jpeg.in_color_space = JCS_RGB;
    jpeg_set_defaults(&jpeg);
    jpeg_set_quality(&jpeg, 92, TRUE);
    jpeg_start_compress(&jpeg, TRUE);
    while (jpeg.next_scanline < jpeg.image_height) {
        for (size_t column = 0; column < width; ++column) {
            if (source != nullptr) {
                const auto rgb = source->rgb(column, jpeg.next_scanline);
                std::copy(rgb.begin(), rgb.end(), scanline.data() + column * 3);
            } else {
                const auto& rgb = kRgbBars[column * kRgbBars.size() / width];
                std::copy(rgb.begin(), rgb.end(), scanline.data() + column * 3);
            }
        }
        auto* row = scanline.data();
        jpeg_write_scanlines(&jpeg, &row, 1);
    }
    jpeg_finish_compress(&jpeg);

    const size_t trailer = capacity - sizeof(camera3_jpeg_blob_t);
    if (work->size == 0 || work->size > trailer) return false;
    void* data = nullptr;
    if (mapper.lock(handle, kWriteOften, Rect(static_cast<int32_t>(capacity), 1), &data) != 0) return false;
    auto* out = static_cast<uint8_t*>(data);
    std::memcpy(out, work->compressed, work->size);
    const camera3_jpeg_blob_t marker{CAMERA3_JPEG_BLOB_ID, static_cast<uint32_t>(work->size)};
    std::memcpy(out + trailer, &marker, sizeof(marker));
    return mapper.unlock(handle) == 0;
}
}  // namespace guise::camera::probe
