#pragma once

#include <stdint.h>
#include <stdio.h>

#define GUISE_FRAME_RING_PATH "/system/lib64/drm/guise-frame-ring"
#define GUISE_LIVE_FRAME_MAGIC "GVNV"
#define GUISE_TARGET_PATH "/system/lib64/drm/guise-target"
#define GUISE_FRAME_HISTORY_SLOTS 512
#define GUISE_FRAME_HISTORY_NS 5120000000LL
#define GUISE_FRAME_HISTORY_BYTES (320U * 1024U * 1024U)
#define GUISE_MAX_FRAME_SIDE 1600

struct GuiseLiveFrameHeader {
    char magic[4];
    uint32_t width;
    uint32_t height;
};

struct GuiseFrameEntry {
    uint64_t position;
    int64_t published_ns;
    uint32_t width;
    uint32_t height;
};

// One writer, read-only mappings in CameraService and the vendor ISP.
// Indices are monotonic. Retire an entry before reusing its descriptor or bytes.
struct GuiseFrameRing {
    uint64_t first;
    uint64_t next;
    struct GuiseFrameEntry entries[GUISE_FRAME_HISTORY_SLOTS];
};
