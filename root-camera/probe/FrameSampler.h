#pragma once

#include "FrameSource.h"

#include <algorithm>
#include <array>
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
        const bool useWidth = width * sourceHeight <= height * sourceWidth;
        const uint32_t fittedWidth = useWidth ? width : height * sourceWidth / sourceHeight;
        const uint32_t fittedHeight = useWidth ? width * sourceHeight / sourceWidth : height;
        if (fittedWidth == 0 || fittedHeight == 0) return;
        const uint32_t left = (width - fittedWidth) / 2;
        const uint32_t top = (height - fittedHeight) / 2;
        for (uint32_t i = 0; i < fittedWidth; ++i) {
            const uint32_t x = i * sourceWidth / fittedWidth;
            columns_[left + i] = mirror ? sourceWidth - 1 - x : x;
        }
        for (uint32_t i = 0; i < fittedHeight; ++i) rows_[top + i] = i * sourceHeight / fittedHeight;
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
