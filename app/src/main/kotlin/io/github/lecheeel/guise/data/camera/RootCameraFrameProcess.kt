package io.github.lecheeel.guise.data.camera

import io.github.lecheeel.guise.hook.hooker.camera.CameraFrameFeed
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import java.io.BufferedOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Entry point of the media decoder owned by the root camera supervisor. */
object RootCameraFrameProcess {
    @JvmStatic
    fun main(arguments: Array<String>) {
        require(arguments.size == 2)
        val type = CameraMediaType.valueOf(arguments[1])
        CameraFrameFeed(File(arguments[0]), type).use { feed ->
            val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .put("GVNV".toByteArray(Charsets.US_ASCII))
                .putInt(feed.width).putInt(feed.height).array()
            val output = BufferedOutputStream(System.out)
            output.write(header)
            var last: ByteArray? = null
            while (true) {
                val frame = feed.frame()
                if (frame != null && frame !== last) {
                    output.write(frame)
                    output.flush()
                    if (System.out.checkError() || type == CameraMediaType.IMAGE) return
                    last = frame
                }
                Thread.sleep(15)
            }
        }
    }
}
