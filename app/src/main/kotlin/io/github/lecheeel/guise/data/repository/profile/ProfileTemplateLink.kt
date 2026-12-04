package io.github.lecheeel.guise.data.repository.profile

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

internal class ProfileTemplateLink(
    private val connect: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpsURLConnection },
) {
    suspend fun read(link: String): List<ProfileTemplate> = withContext(Dispatchers.IO) {
        var uri = parseTemplateLink(link)
        val context = currentCoroutineContext()
        val start = System.nanoTime()

        fun checkActive() {
            context.ensureActive()
            if (System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(20)) throw IOException("Template download timed out")
        }

        repeat(5) {
            checkActive()
            val connection = connect(uri).apply {
                connectTimeout = 6_000
                readTimeout = 6_000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Accept", "application/json, text/plain, application/octet-stream")
            }
            try {
                when (val status = connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val body = object : FilterInputStream(connection.inputStream) {
                            override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                                checkActive()
                                return super.read(buffer, offset, count)
                            }
                        }
                        return@withContext body.use(ProfileTemplateTransfer::read)
                    }
                    301, 302, 303, 307, 308 -> {
                        val target = connection.getHeaderField("Location") ?: throw IOException("Missing redirect location")
                        uri = parseTemplateLink(uri.resolve(target).toString())
                    }
                    else -> throw IOException("Template server returned HTTP $status")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many template redirects")
    }
}

internal const val MAX_TEMPLATE_LINK_LENGTH = 4096

internal fun parseTemplateLink(link: String): URI {
    val text = link.trim()
    require(text.length in 1..MAX_TEMPLATE_LINK_LENGTH)
    return URI.create(text).also { uri ->
        require(uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.rawUserInfo == null)
    }
}
