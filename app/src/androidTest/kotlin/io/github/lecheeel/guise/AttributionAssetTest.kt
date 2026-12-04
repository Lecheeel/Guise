package io.github.lecheeel.guise

import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.ui.screen.launch.dataAttributions
import io.github.lecheeel.guise.ui.screen.launch.libraryAttributions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class AttributionAssetTest {
    @Test
    fun attributionEntriesLinkUpstreamAndReadTheirPackagedNotices() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        val entries = dataAttributions + libraryAttributions
        assertEquals(entries.size, entries.map { it.id }.distinct().size)
        entries.forEach { entry ->
            val url = URI(entry.sourceUrl)
            assertEquals(entry.id, "https", url.scheme)
            assertTrue(entry.id, url.host.isNotBlank())
            entry.noticeAsset?.let { asset ->
                assertTrue(asset, assets.open(asset).bufferedReader().use { it.readText().isNotBlank() })
            }
            entry.licenseAsset?.let { asset ->
                val body = assets.open(asset).bufferedReader().use { it.readText() }
                assertTrue(asset, "Version 2.0, January 2004" in body && "END OF TERMS AND CONDITIONS" in body)
            }
        }
    }
}
