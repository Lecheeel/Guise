#pragma once

#include "FrameSource.h"

#include <cutils/native_handle.h>
#include <array>
#include <cstdint>

namespace guise::camera::probe {
struct RawCalibration {
    uint8_t cfa;
    int32_t white;
    std::array<int32_t, 4> black;
};

bool drawYuv(const buffer_handle_t* handleSlot, FrameView frame, int sensorOrientation, bool* reused,
             bool allowGpu, bool reportError);
bool drawRaw(buffer_handle_t handle, uint32_t width, uint32_t height,
             const RawCalibration& calibration, FrameView frame, int sensorOrientation);
bool drawJpeg(buffer_handle_t handle, uint32_t width, uint32_t height, size_t bufferSize, FrameView frame);
}  // namespace guise::camera::probe
