#pragma once

#include <stdint.h>

#define GUISE_LIVE_FRAME_PATH "/system/lib64/drm/guise-frame"
#define GUISE_LIVE_FRAME_NEXT "/system/lib64/drm/guise-frame-next"
#define GUISE_LIVE_FRAME_MAGIC "GVNV"
#define GUISE_TARGET_PATH "/system/lib64/drm/guise-target"

struct GuiseLiveFrameHeader {
    char magic[4];
    uint32_t width;
    uint32_t height;
};
