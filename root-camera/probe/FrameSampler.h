#pragma once

#include "FrameSource.h"

#include <algorithm>
#include <array>
#include <cstddef>
#include <cstring>
#include <utility>
#include <vector>

namespace guise::camera::probe {
inline constexpr std::array<std::array<uint8_t, 3>, 8> kRgbBars{{
    {255, 255, 255}, {255, 255, 0}, {0, 255, 255}, {0, 255, 0},
    {255, 0, 255}, {255, 0, 0}, {0, 0, 255}, {0, 0, 0},
}};

enum class FrameRotation { None, Clockwise, CounterClockwise, HalfTurn };

class FrameSampler {
public:
    FrameSampler(FrameView frame, uint32_t width, uint32_t height,
                 FrameRotation rotation = FrameRotation::None, bool mirror = false)
        : frame_(frame), rotation_(rotation), columns_(width, -1), rows_(height, -1) {
        if (frame.width == 0 || frame.height == 0) return;
        const bool quarterTurn = rotation == FrameRotation::Clockwise ||
                                 rotation == FrameRotation::CounterClockwise;
        const uint32_t sourceWidth = quarterTurn ? frame.height : frame.width;
        const uint32_t sourceHeight = quarterTurn ? frame.width : frame.height;
        const bool cropWidth = width * sourceHeight < height * sourceWidth;
        const uint32_t cropWidthPixels = cropWidth ? std::max(1u, width * sourceHeight / height) : sourceWidth;
        const uint32_t cropHeightPixels = cropWidth ? sourceHeight : std::max(1u, height * sourceWidth / width);
        const uint32_t left = (sourceWidth - cropWidthPixels) / 2;
        const uint32_t top = (sourceHeight - cropHeightPixels) / 2;
        for (uint32_t i = 0; i < width; ++i) {
            const uint32_t x = left + i * cropWidthPixels / width;
            columns_[i] = mirror ? sourceWidth - 1 - x : x;
        }
        for (uint32_t i = 0; i < height; ++i) rows_[i] = top + i * cropHeightPixels / height;
    }

    void writeNv21Luma(uint8_t* output, size_t width, size_t height, size_t stride) const {
        const auto [x0, y0] = coordinates(0, 0);
        const auto [xn, yn] = coordinates(width - 1, 0);
        const bool transposed = rotation_ == FrameRotation::Clockwise || rotation_ == FrameRotation::CounterClockwise;
        std::vector<ptrdiff_t> offsets(width);
        for (size_t column = 0; column < width; ++column) {
            const auto [x, y] = coordinates(column, 0);
            offsets[column] = static_cast<ptrdiff_t>(y - y0) * frame_.width + (x - x0);
        }
        const bool contiguous = !transposed && yn == y0 && xn - x0 == static_cast<ptrdiff_t>(width) - 1;
        for (size_t row = 0; row < height; ++row) {
            auto* pixels = output + row * stride;
            if (row != 0 && rows_[row] == rows_[row - 1]) {
                std::memcpy(pixels, pixels - stride, width);
                continue;
            }
            const auto [x, y] = coordinates(0, row);
            const size_t origin = static_cast<size_t>(y) * frame_.width + x;
            const auto* input = frame_.data + origin;
            if (contiguous) {
                std::memcpy(pixels, input, width);
            } else {
                for (size_t column = 0; column < width; ++column) pixels[column] = input[offsets[column]];
            }
        }
    }

    bool sameSourceRow(size_t first, size_t second) const { return rows_[first] == rows_[second]; }
    bool sameSourceColumn(size_t first, size_t second) const { return columns_[first] == columns_[second]; }

    std::array<int, 3> rgb(size_t column, size_t row) const {
        if (frame_.nv21) {
            const auto yuv = nv21(column, row);
            const int y = 298 * (yuv[0] - 16);
            const int u = yuv[1] - 128;
            const int v = yuv[2] - 128;
            const auto component = [](int value) { return std::clamp((value + 128) >> 8, 0, 255); };
            return {component(y + 409 * v), component(y - 100 * u - 208 * v), component(y + 516 * u)};
        }
        const auto [x, y] = coordinates(column, row);
        if (x < 0 || y < 0) return {};
        const uint8_t* rgb = frame_.data + 4 * (static_cast<size_t>(y) * frame_.width + x);
        return {rgb[0], rgb[1], rgb[2]};
    }

    std::array<int, 3> nv21(size_t column, size_t row) const {
        const auto [x, y] = coordinates(column, row);
        if (x < 0 || y < 0) return {16, 128, 128};
        const size_t stride = frame_.width;
        const uint8_t* uv = frame_.data + stride * frame_.height + stride * (y / 2) + (x & ~1);
        return {frame_.data[y * stride + x], uv[1], uv[0]};
    }

private:
    std::pair<int32_t, int32_t> coordinates(size_t column, size_t row) const {
        const int32_t x = columns_[column];
        const int32_t y = rows_[row];
        if (x < 0 || y < 0) return {-1, -1};
        switch (rotation_) {
            case FrameRotation::Clockwise: return {y, frame_.height - 1 - x};
            case FrameRotation::CounterClockwise: return {frame_.width - 1 - y, x};
            case FrameRotation::HalfTurn: return {frame_.width - 1 - x, frame_.height - 1 - y};
            case FrameRotation::None: return {x, y};
        }
        return {-1, -1};
    }

    FrameView frame_;
    FrameRotation rotation_;
    std::vector<int32_t> columns_;
    std::vector<int32_t> rows_;
};

}  // namespace guise::camera::probe
