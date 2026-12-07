#pragma once

#include <stdint.h>
#include <stdio.h>

#define GUISE_LIVE_FRAME_PATH "/system/lib64/drm/guise-frame"
#define GUISE_LIVE_FRAME_NEXT "/system/lib64/drm/guise-frame-next"
#define GUISE_LIVE_FRAME_MAGIC "GVNV"
#define GUISE_TARGET_PATH "/system/lib64/drm/guise-target"
#define GUISE_FRAME_HISTORY "/system/lib64/drm/history"
#define GUISE_FRAME_INTERVAL_NS 10000000LL
#define GUISE_FRAME_HISTORY_SLOTS 512

static inline void guise_history_path(char* path, size_t size, int64_t slot) {
    snprintf(path, size, GUISE_FRAME_HISTORY "/%u", (unsigned)(slot % GUISE_FRAME_HISTORY_SLOTS));
}

struct GuiseLiveFrameHeader {
    char magic[4];
    uint32_t width;
    uint32_t height;
};

struct GuisePublishedFrameHeader {
    struct GuiseLiveFrameHeader frame;
    int64_t published_ns;
};
