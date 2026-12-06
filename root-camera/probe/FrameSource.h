#pragma once

#include <cstdint>

namespace guise::camera::probe {

struct FrameView {
    const uint8_t* rgba;
    uint32_t width;
    uint32_t height;
};

FrameView frameAt(int64_t timestamp);

}  // namespace guise::camera::probe
