package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateLink
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.hook.profile.HookProfiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID

class ProfileTemplateLinkTest {
    @Test
    fun followsRelativeHttpsRedirectAndValidatesTheTemplateDocument() {
        val host = "https://example.org"
        val fixture = ProfileTemplate(UUID.randomUUID().toString(), "办公", ProfileTemplateKind.APP, HookProfiles(fontScale = 1.3f))
        val document = ByteArrayOutputStream().apply { ProfileTemplateTransfer.write(this, listOf(fixture)) }.toByteArray()
        val first = Response(URI.create("$host/start"), 302, "/data/templates.json")
        val second = Response(URI.create("$host/data/templates.json"), 200, bytes = document)
        val calls = mutableListOf<URI>()
        val importer = ProfileTemplateLink {
            calls += it
            if (it.path == "/start") first else second
        }
        assertEquals(listOf(fixture), runBlocking { importer.read(first.url.toString()) })
        assertEquals(listOf(first.url.toURI(), second.url.toURI()), calls)
        assertTrue(first.disconnected && second.disconnected)
        assertFalse(first.instanceFollowRedirects)
    }

    @Test
    fun rejectsCleartextRedirectAndOversizeWithoutReturningTemplates() {
        val uri = URI.create("https://example.org/start")
        val redirect = Response(uri, 302, "http://example.org/cleartext")
        var calls = 0
        val importer = ProfileTemplateLink {
            calls++
            redirect
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { importer.read(uri.toString()) } }
        assertEquals(1, calls)
        assertTrue(redirect.disconnected)

        val oversized = Response(uri, 200, bytes = ByteArray(2 * 1024 * 1024 + 1))
        assertThrows(IllegalArgumentException::class.java) { runBlocking { ProfileTemplateLink { oversized }.read(uri.toString()) } }
        assertTrue(oversized.disconnected)
    }

    private class Response(uri: URI, private val status: Int, private val location: String? = null, private val bytes: ByteArray = byteArrayOf()) :
        HttpURLConnection(uri.toURL()) {
        var disconnected = false
            private set

        override fun getResponseCode() = status
        override fun getHeaderField(name: String?) = if (name == "Location") location else null
        override fun getInputStream() = bytes.inputStream()
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun connect() = Unit
    }
}
