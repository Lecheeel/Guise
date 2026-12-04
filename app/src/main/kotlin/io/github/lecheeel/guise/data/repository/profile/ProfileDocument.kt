package io.github.lecheeel.guise.data.repository.profile

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

internal const val MAX_PROFILE_DOCUMENT_BYTES = 2 * 1024 * 1024

internal fun InputStream.readProfileDocument(): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val length = read(buffer)
        if (length < 0) break
        require(bytes.size() + length <= MAX_PROFILE_DOCUMENT_BYTES) { "Profile document is too large" }
        bytes.write(buffer, 0, length)
    }
    return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString().removePrefix("\uFEFF")
}

internal fun OutputStream.writeProfileDocument(content: String) {
    val bytes = content.encodeToByteArray()
    require(bytes.size <= MAX_PROFILE_DOCUMENT_BYTES) { "Profile document is too large" }
    write(bytes)
}
