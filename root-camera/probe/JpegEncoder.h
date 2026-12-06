#pragma once

#include "FrameSampler.h"

namespace guise::camera::probe {

std::vector<uint8_t> encodeJpeg(FrameView frame, uint32_t width, uint32_t height,
                                FrameRotation rotation = FrameRotation::None, bool mirror = false);

}  // namespace guise::camera::probe
