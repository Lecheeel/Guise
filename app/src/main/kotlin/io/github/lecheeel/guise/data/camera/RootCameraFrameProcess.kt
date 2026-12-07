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
        require(arguments.size == 3)
        val type = CameraMediaType.valueOf(arguments[1])
        CameraFrameFeed(File(arguments[0]), type, arguments[2].toInt()).use { feed ->
            val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .put("GVNV".toByteArray(Charsets.US_ASCII))
            val output = BufferedOutputStream(System.out)
            while (true) {
                val frame = feed.frame()
                header.putInt(4, frame.width).putInt(8, frame.height)
                output.write(header.array())
                output.write(frame.data)
                output.flush()
                if (System.out.checkError() || type == CameraMediaType.IMAGE) return
            }
        }
    }
}
