package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.CatalogDevice
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.LocalBuildIdentity
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.ui.screen.profile.editor.SystemProfileChanges
import io.github.lecheeel.guise.ui.screen.profile.editor.applySystemProfileSelection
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
    fun reviewDefaultsToEmptyFieldsAndAppliesOnlyCheckedChanges() {
        val existing = profile.copy(packageName = "com.example.app", properties = profile.properties.copy(model = "Manual model"))
        val catalogEntry = CatalogDevice(1, "Redmi", "Redmi K50", local.model, local.codename)
        val review = SystemProfileChanges(existing, catalogEntry.applyTo(existing, local))
        assertEquals(listOf(R.string.device), review.defaultSelection.toList())
        assertEquals(existing.copy(properties = existing.properties.copy(device = local.codename)),
            applySystemProfileSelection(existing, review.selection(review.defaultSelection)))
        val newer = existing.copy(properties = existing.properties.copy(product = "New product"), wifiSsid = "New network")
        assertEquals(newer.copy(properties = newer.properties.copy(model = local.model)),
            applySystemProfileSelection(newer, review.selection(intArrayOf(R.string.model))))
        val brandOnly = HookProfiles.fromJsonStr(review.selection(intArrayOf(R.string.brand)).toJsonStr())
        assertEquals(newer.copy(properties = newer.properties.copy(brand = local.brand)),
            applySystemProfileSelection(newer, brandOnly))
        assertEquals(existing, applySystemProfileSelection(existing, review.selection(intArrayOf(R.string.product, R.string.fingerprint))))
    }

    @Test
    fun searchTreatsUserInputAsLiteralUnicodePrefixes() {
        assertEquals("\"SM*\" \"S928B*\"", DeviceCatalog.terms("ＳＭ－Ｓ９２８Ｂ"))
        assertEquals("\"OR*\" \"红米*\" \"K50*\"", DeviceCatalog.terms("OR (红米 K50)"))
        assertEquals("", DeviceCatalog.terms(":**"))
    }
}
