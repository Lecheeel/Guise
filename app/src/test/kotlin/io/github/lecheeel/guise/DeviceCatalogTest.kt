package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.CatalogDevice
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.ui.screen.profile.editor.SystemProfileChanges
import io.github.lecheeel.guise.ui.screen.profile.editor.replaceDeviceIdentity
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceCatalogTest {
    private val local = PropertiesProfile(model = "22041211AC", device = "rubens", brand = "redmi", manufacturer = "Xiaomi", buildId = "Local build")
    private val profile = HookProfiles(
        properties = PropertiesProfile(
            brand = "Guise",
            manufacturer = "Guise",
            product = "guise_phone_1",
            fingerprint = "Guise/guise_phone_1/guise_phone_1:15/ID/123:userdebug/test-keys",
            customProperties = mapOf(
                "ro.vendor.build.fingerprint" to "Old firmware",
                "ro.product.brand" to "Guise",
                "ro.product.vendor.device" to "Old device",
                "ro.build.version.incremental" to "Old build",
                "ro.build.type" to "userdebug",
                "ro.hardware" to "ranchu",
                "ro.example.test" to "Keep custom value",
            ),
        ),
        wifiSsid = "Keep this network",
    )

    @Test
    fun matchingCatalogEntryUsesLocalBuildValuesAndClearsConflictingKeys() {
        val catalogEntry = CatalogDevice(1, "Redmi", "Redmi K50", "22041211AC", "rubens")
        val applied = profile.replaceDeviceIdentity(catalogEntry.identity(local))
        assertEquals(profile.copy(properties = local.copy(customProperties = mapOf("ro.example.test" to "Keep custom value"))), applied)
    }

    @Test
    fun otherCatalogVariantsUseTheirCatalogBrandAndFollowSystemForMissingFields() {
        val foreign = CatalogDevice(1, "Samsung", "Galaxy S24 Ultra", "SM-S928B", "e3q")
        val applied = profile.replaceDeviceIdentity(foreign.identity(local))
        assertEquals(profile.copy(properties = PropertiesProfile(
            brand = "Samsung", manufacturer = null, model = "SM-S928B", device = "e3q",
            customProperties = mapOf("ro.example.test" to "Keep custom value"),
        )), applied)

        val pixel = CatalogDevice(2, "Google", "Pixel 8", "Pixel 8", "shiba")
        assertEquals("Google", pixel.identity(local).manufacturer)
        assertEquals("Google", pixel.identity(local).brand)
    }

    @Test
    fun catalogReviewSelectsAllChangesIncludingClearsAndKeepsExplicitDeselections() {
        val existing = profile.copy(packageName = "com.example.app")
        val replacement = existing.replaceDeviceIdentity(CatalogDevice(1, "Samsung", "Galaxy S24 Ultra", "SM-S928B", "e3q").identity(local))
        val review = SystemProfileChanges(existing, replacement, selectAll = true)
        assertEquals(replacement, review.applySelection(review.defaultSelection))
        assertEquals(existing.copy(properties = existing.properties.copy(model = "SM-S928B")),
            review.applySelection(intArrayOf(R.string.model)))
        assertEquals(existing.copy(properties = existing.properties.copy(fingerprint = null)),
            review.applySelection(intArrayOf(R.string.fingerprint)))
    }

    @Test
    fun searchTreatsUserInputAsLiteralUnicodePrefixes() {
        assertEquals("\"SM*\" \"S928B*\"", DeviceCatalog.terms("ＳＭ－Ｓ９２８Ｂ"))
        assertEquals("\"OR*\" \"红米*\" \"K50*\"", DeviceCatalog.terms("OR (红米 K50)"))
        assertEquals("", DeviceCatalog.terms(":**"))
    }
}
