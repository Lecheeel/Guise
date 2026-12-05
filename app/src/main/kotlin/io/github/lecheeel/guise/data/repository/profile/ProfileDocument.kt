package io.github.lecheeel.guise.data.repository.profile

import io.github.lecheeel.guise.util.readUtf8Document
import java.io.InputStream
import java.io.OutputStream

internal const val MAX_PROFILE_DOCUMENT_BYTES = 2 * 1024 * 1024

internal fun InputStream.readProfileDocument(): String = readUtf8Document(MAX_PROFILE_DOCUMENT_BYTES)

internal fun OutputStream.writeProfileDocument(content: String) {
    val bytes = content.encodeToByteArray()
    require(bytes.size <= MAX_PROFILE_DOCUMENT_BYTES) { "Profile document is too large" }
    write(bytes)
}
