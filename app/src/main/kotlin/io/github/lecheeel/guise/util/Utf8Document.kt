package io.github.lecheeel.guise.util

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

internal fun InputStream.readUtf8Document(maxBytes: Int): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val length = read(buffer)
        if (length < 0) break
        require(length <= maxBytes - bytes.size()) { "Document is too large" }
        bytes.write(buffer, 0, length)
    }
    return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString().removePrefix("\uFEFF")
}
