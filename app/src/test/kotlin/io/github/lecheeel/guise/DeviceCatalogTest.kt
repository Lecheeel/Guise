package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.CatalogDevice
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.LocalBuildIdentity
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceCatalogTest {
    private val local = LocalBuildIdentity("22041211AC", "rubens", "Redmi", "Xiaomi")
    private val profile = HookProfiles(
        properties = PropertiesProfile(brand = "Manual brand", manufacturer = "Manual maker", product = "Manual product"),
        wifiSsid = "Keep this network",
    )

    @Test
    fun applierUsesExactLocalBuildValuesAndPreservesUnrelatedConfiguration() {
        val catalogEntry = CatalogDevice(1, "Redmi", "Redmi K50", local.model, local.codename)
        val applied = catalogEntry.applyTo(profile, local)
        assertEquals(profile.copy(properties = profile.properties.copy(
            model = "22041211AC", device = "rubens", brand = "Redmi", manufacturer = "Xiaomi",
        )), applied)
    }

    @Test
    fun applierKeepsUnverifiedBrandAndMakerIncludingMismatchedVariants() {
        val foreign = CatalogDevice(1, "Redmi", "Redmi K50", "DifferentModel", "rubens")
        val applied = foreign.applyTo(profile, local)
        assertEquals(profile.copy(properties = profile.properties.copy(model = foreign.model, device = "rubens")), applied)

        val pixel = CatalogDevice(2, "Google", "Pixel 8", "Pixel 8", "shiba")
        assertEquals("Google", pixel.applyTo(profile, local).properties.manufacturer)
        assertEquals("Manual brand", pixel.applyTo(profile, local).properties.brand)
    }

    @Test
    fun searchTreatsUserInputAsLiteralUnicodePrefixes() {
        assertEquals("\"SM*\" \"S928B*\"", DeviceCatalog.terms("ＳＭ－Ｓ９２８Ｂ"))
        assertEquals("\"OR*\" \"红米*\" \"K50*\"", DeviceCatalog.terms("OR (红米 K50)"))
        assertEquals("", DeviceCatalog.terms(":**"))
    }
}
