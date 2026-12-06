#pragma once

#include <cstdint>
#include <memory>

namespace guise::camera::probe {

struct FrameView {
    const uint8_t* data = nullptr;
    uint32_t width = 0;
    uint32_t height = 0;
    bool nv21 = false;
    std::shared_ptr<void> mapping;
};

FrameView frameAt(int64_t timestamp);

}  // namespace guise::camera::probe
