package io.github.lecheeel.guise

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.ui.screen.profile.editor.SystemProfileChanges
import io.github.lecheeel.guise.ui.screen.profile.editor.applySystemProfileSelection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCatalogDatabaseTest {
    @Test
    fun packagedIndexSupportsRealVariantsBrandFiltersPagingAndRandomSelection() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val catalog = DeviceCatalog(instrumentation.targetContext)
        val initialTime = SystemClock.elapsedRealtime()
        val k50 = catalog.search("Redmi", "22041211AC", 0).devices.first()
        val firstSearch = SystemClock.elapsedRealtime() - initialTime
        assertEquals("22041211AC", k50.model)
        assertEquals("rubens", k50.codename)
        assertEquals(k50, catalog.lookup(k50.id))
        if (Build.MODEL == k50.model && Build.DEVICE == k50.codename) {
            val profile = k50.applyTo(HookProfiles.Empty)
            assertEquals(Build.BRAND, profile.properties.brand)
            assertEquals(Build.MANUFACTURER, profile.properties.manufacturer)
        }
        val draft = HookProfiles(
            properties = PropertiesProfile(model = "Manual model", brand = "Manual brand", manufacturer = null, product = "Manual product"),
            fontScale = 1.25f,
        )
        val changes = SystemProfileChanges(draft, k50.applyTo(draft))
        val maker = Build.MANUFACTURER.takeIf { Build.MODEL == k50.model && Build.DEVICE == k50.codename && it.isNotBlank() }
        assertEquals(draft.copy(properties = draft.properties.copy(device = "rubens", manufacturer = maker)),
            applySystemProfileSelection(draft, changes.selection(changes.defaultSelection)))
        assertEquals(draft.copy(properties = draft.properties.copy(model = k50.model)),
            applySystemProfileSelection(draft, changes.selection(intArrayOf(R.string.model))))

        val samsung = catalog.search("Samsung", "ＳＭ－Ｓ９２８Ｂ", 0).devices.first()
        assertEquals("SM-S928B", samsung.model)
        assertEquals("e3q", samsung.codename)
        assertEquals(samsung, catalog.pick("Samsung", "SM-S928B"))
        assertTrue(catalog.search("Redmi", "SM-S928B", 0).devices.isEmpty())
        assertTrue(catalog.brands().containsAll(listOf("Samsung", "Redmi", "Google")))

        val firstPage = catalog.search("Samsung", "", 0)
        val secondPage = catalog.search("Samsung", "", 1)
        assertTrue(firstPage.hasMore)
        assertEquals(DeviceCatalog.PAGE_SIZE, firstPage.devices.size)
        assertTrue(firstPage.devices.map { it.id }.intersect(secondPage.devices.map { it.id }.toSet()).isEmpty())

        val samples = List(7) {
            val start = SystemClock.elapsedRealtime()
            catalog.search(null, "Galaxy S24", 0)
            SystemClock.elapsedRealtime() - start
        }
        instrumentation.sendStatus(2, Bundle().apply {
            putLong("catalog.first_search_ms", firstSearch)
            putLong("catalog.warm_search_median_ms", samples.sorted()[samples.size / 2])
        })
    }
}
