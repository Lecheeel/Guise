package io.github.lecheeel.guise.data.repository.profile

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

internal const val MAX_TEMPLATE_QR_IMAGES = 64
private const val CHUNK_LENGTH = 1320
private const val SINGLE_QR_BYTES = 1700
private const val PART_PREFIX = "guise-parts:1:"
private val digestPattern = Regex("[0-9a-f]{64}")
private val chunkPattern = Regex("[A-Za-z0-9_-]+")

internal sealed interface TemplateQrResult {
    data class Complete(val template: ProfileTemplate) : TemplateQrResult
    data class Incomplete(val parts: TemplateQrParts) : TemplateQrResult
}

internal class TemplateQrParts private constructor(
    private val digest: String,
    val total: Int,
    private val chunks: Map<Int, String>,
) {
    val received: Int get() = chunks.size

    fun add(previous: TemplateQrParts): TemplateQrParts {
        if (digest != previous.digest || total != previous.total) throw DifferentTemplateQr()
        require(chunks.all { (index, content) -> previous.chunks[index]?.let { it == content } ?: true })
        return TemplateQrParts(digest, total, previous.chunks + chunks)
    }

    fun result(): TemplateQrResult {
        if (received != total) return TemplateQrResult.Incomplete(this)
        val encoded = (1..total).joinToString("") { index -> chunks.getValue(index) }
        val compressed = Base64.getUrlDecoder().decode(encoded)
        require(sha256(compressed) == digest)
        return InflaterInputStream(compressed.inputStream()).use { stream ->
            TemplateQrResult.Complete(ProfileTemplateTransfer.read(stream).single())
        }
    }

    companion object {
        internal fun parse(payload: String): TemplateQrParts {
            val fields = payload.removePrefix(PART_PREFIX).split(':', limit = 4)
            require(fields.size == 4 && digestPattern.matches(fields[0]))
            val index = fields[1].toIntOrNull() ?: throw IllegalArgumentException("Invalid QR page number")
            val total = fields[2].toIntOrNull() ?: throw IllegalArgumentException("Invalid QR page count")
            val chunk = fields[3]
            require(total in 1..MAX_TEMPLATE_QR_IMAGES && index in 1..total)
            require(chunk.length in 1..CHUNK_LENGTH && (index == total || chunk.length == CHUNK_LENGTH) && chunkPattern.matches(chunk))
            return TemplateQrParts(fields[0], total, mapOf(index to chunk))
        }
    }
}

internal fun templateQrPayloads(template: ProfileTemplate): List<String> {
    val json = ProfileTemplateTransfer.compactTemplate(template)
    val bytes = json.encodeToByteArray()
    if (bytes.size <= SINGLE_QR_BYTES) return listOf(json)
    if (bytes.size > MAX_PROFILE_DOCUMENT_BYTES) throw TemplateQrTooLarge()
    val packed = ByteArrayOutputStream()
    DeflaterOutputStream(packed).use { it.write(bytes) }
    val compressed = packed.toByteArray()
    val digest = sha256(compressed)
    val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(compressed)
    val chunks = encoded.chunked(CHUNK_LENGTH)
    if (chunks.size > MAX_TEMPLATE_QR_IMAGES) throw TemplateQrTooLarge()
    return chunks.mapIndexed { index, content -> "$PART_PREFIX$digest:${index + 1}:${chunks.size}:$content" }
}

internal fun assembleTemplateQr(payloads: Sequence<String>, previous: TemplateQrParts? = null): TemplateQrResult {
    var parts = previous
    var whole: ProfileTemplate? = null
    for (payload in payloads) {
        require(payload.encodeToByteArray().size <= SINGLE_QR_BYTES)
        if (payload.startsWith(PART_PREFIX)) {
            if (whole != null) throw DifferentTemplateQr()
            val part = TemplateQrParts.parse(payload)
            parts = parts?.let(part::add) ?: part
        } else {
            if (parts != null) throw DifferentTemplateQr()
            val template = ProfileTemplateTransfer.read(payload.byteInputStream()).single()
            if (whole != null && whole != template) throw DifferentTemplateQr()
            whole = template
        }
    }
    return parts?.result() ?: TemplateQrResult.Complete(requireNotNull(whole))
}

private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

internal class TemplateQrTooLarge : IllegalArgumentException()
internal class DifferentTemplateQr : IllegalArgumentException()
