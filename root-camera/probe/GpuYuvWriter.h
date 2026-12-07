#pragma once

#include <hardware/gralloc.h>

namespace guise::camera::probe {

// The caller retains the native window buffer and waits for its producer fence.
bool drawGpuYuv(const buffer_handle_t* handle, const uint8_t* nv21, uint32_t width,
                uint32_t height, bool reportError);

}
