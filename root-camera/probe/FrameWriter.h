#pragma once

#include <cutils/native_handle.h>
#include <cstdint>

namespace guise::camera::probe {
bool drawBars(buffer_handle_t handle);
bool drawRawBars(buffer_handle_t handle, uint32_t width, uint32_t height);
}  // namespace guise::camera::probe
