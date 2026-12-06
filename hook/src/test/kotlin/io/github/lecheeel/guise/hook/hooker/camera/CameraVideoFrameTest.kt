package io.github.lecheeel.guise.hook.hooker.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class CameraVideoFrameTest {
    @Test
    fun jpegExpandsVideoRangeWithoutChangingAnalysisBytes() {
        val limited = byteArrayOf(16, 235.toByte(), 126, 81, 240.toByte(), 16)
        val frame = CameraVideoFrame(2, 2, limited)

        assertArrayEquals(byteArrayOf(0, 255.toByte(), 128.toByte(), 76, 255.toByte(), 0), frame.jpegNv21(2, 2))
        assertArrayEquals(byteArrayOf(16, 235.toByte(), 126, 81, 240.toByte(), 16), frame.nv21(2, 2))
    }
}
