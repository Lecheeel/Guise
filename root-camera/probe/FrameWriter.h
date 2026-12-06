#pragma once

#include "FrameSource.h"

#include <cutils/native_handle.h>
#include <cstdint>

namespace guise::camera::probe {
bool drawYuv(buffer_handle_t handle, FrameView frame);
bool drawRaw(buffer_handle_t handle, uint32_t width, uint32_t height, FrameView frame);
}  // namespace guise::camera::probe
