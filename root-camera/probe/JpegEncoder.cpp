#include "JpegEncoder.h"

#include <cstdio>
#include <cstdlib>
#include <setjmp.h>
#include <jpeglib.h>

namespace guise::camera::probe {
namespace {

struct JpegWork {
    jpeg_error_mgr errors;
    jmp_buf abort;
    jpeg_compress_struct compressor{};
    unsigned char* compressed = nullptr;
    unsigned long size = 0;

    ~JpegWork() {
        jpeg_destroy_compress(&compressor);
        std::free(compressed);
    }
};

}  // namespace

std::vector<uint8_t> encodeJpeg(FrameView frame, uint32_t width, uint32_t height,
                                FrameRotation rotation, bool mirror) {
    if (width == 0 || height == 0 || width > 8192 || height > 8192) return {};
    auto work = std::make_unique<JpegWork>();
    auto& jpeg = work->compressor;
    std::vector<JSAMPLE> scanline(width * 3);
    const auto source = frame.data == nullptr ? nullptr :
        std::make_unique<FrameSampler>(frame, width, height, rotation, mirror);
    jpeg.err = jpeg_std_error(&work->errors);
    work->errors.error_exit = [](j_common_ptr reason) {
        auto* state = reinterpret_cast<JpegWork*>(reason->err);
        longjmp(state->abort, 1);
    };
    if (setjmp(work->abort) != 0) return {};
    jpeg_create_compress(&jpeg);
    jpeg_mem_dest(&jpeg, &work->compressed, &work->size);
    jpeg.image_width = width;
    jpeg.image_height = height;
    jpeg.input_components = 3;
    jpeg.in_color_space = frame.nv21 ? JCS_YCbCr : JCS_RGB;
    jpeg_set_defaults(&jpeg);
    jpeg_set_quality(&jpeg, 92, TRUE);
    jpeg_start_compress(&jpeg, TRUE);
    while (jpeg.next_scanline < jpeg.image_height) {
        if (source != nullptr && jpeg.next_scanline > 0 &&
                source->sameSourceRow(jpeg.next_scanline, jpeg.next_scanline - 1)) {
            auto* row = scanline.data();
            jpeg_write_scanlines(&jpeg, &row, 1);
            continue;
        }
        for (size_t column = 0; column < width; ++column) {
            if (source != nullptr && column > 0 && source->sameSourceColumn(column, column - 1)) {
                std::copy_n(scanline.data() + (column - 1) * 3, 3, scanline.data() + column * 3);
                continue;
            }
            if (source != nullptr && frame.nv21) {
                const auto yuv = source->nv21(column, jpeg.next_scanline);
                scanline[column * 3] = std::clamp(((yuv[0] - 16) * 255 + 109) / 219, 0, 255);
                for (size_t channel = 1; channel < 3; ++channel) {
                    scanline[column * 3 + channel] =
                        std::clamp(((yuv[channel] - 16) * 255 + 112) / 224, 0, 255);
                }
            } else if (source != nullptr) {
                const auto rgb = source->rgb(column, jpeg.next_scanline);
                std::copy(rgb.begin(), rgb.end(), scanline.data() + column * 3);
            } else {
                const bool quarterTurn = rotation == FrameRotation::Clockwise ||
                                         rotation == FrameRotation::CounterClockwise;
                const bool reverse = quarterTurn ? rotation == FrameRotation::CounterClockwise :
                    (rotation == FrameRotation::HalfTurn) != mirror;
                const size_t axis = quarterTurn ? jpeg.next_scanline : column;
                const size_t extent = quarterTurn ? height : width;
                const size_t band = (reverse ? extent - 1 - axis : axis) * kRgbBars.size() / extent;
                const auto& rgb = kRgbBars[band];
                std::copy(rgb.begin(), rgb.end(), scanline.data() + column * 3);
            }
        }
        auto* row = scanline.data();
        jpeg_write_scanlines(&jpeg, &row, 1);
    }
    jpeg_finish_compress(&jpeg);
    if (work->size == 0) return {};
    return {work->compressed, work->compressed + work->size};
}

}  // namespace guise::camera::probe
