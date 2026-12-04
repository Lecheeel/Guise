package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.CarrierCatalog
import io.github.lecheeel.guise.data.repository.profile.CarrierNumberOptions
import io.github.lecheeel.guise.data.repository.profile.PhoneRegion
import io.github.lecheeel.guise.data.repository.profile.carrierPlmnSearchKey
import io.github.lecheeel.guise.data.repository.profile.carrierPresets
import io.github.lecheeel.guise.data.repository.profile.carrierSearchKey
import io.github.lecheeel.guise.data.repository.profile.isPhoneNumber
import io.github.lecheeel.guise.data.repository.profile.normalizePhoneNumber
import io.github.lecheeel.guise.hook.profile.HookProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class CarrierProfileTest {
    @Test
    fun offlineCatalogRetainsLeadingZerosAndExistingCarrierNames() {
        val source = File("src/main/assets/carrier/operators.json").readText()
        val catalog = CarrierCatalog.fromJson(source)
        assertTrue(catalog.presets.size > 1_600)
        assertTrue(catalog.countries.size > 225)
        val iceland = catalog.presetsFor("is").single { it.plmn == "27401" }
        assertEquals("siminn", iceland.simName.carrierSearchKey())
        assertEquals("27401", "274/01".carrierPlmnSearchKey())
        assertNull("3HK".carrierPlmnSearchKey())
        assertEquals("01", iceland.applyTo(HookProfiles.Empty).mnc)
        assertEquals("is", catalog.countryFor("27401"))
        assertNull(catalog.countryFor("50501"))
        assertEquals("China Mobile", catalog.presetsFor("cn").single { it.plmn == "46000" }.networkName)
    }

    @Test
    fun presetKeepsMncWidthAndPreservesCustomNumberAndOtherSettings() {
        val legacy = HookProfiles.fromJsonStr("""{"simOperator":"310260","wifiSsid":"lab","simPresent":false}""")
        assertNull(legacy.simPhoneNumber)
        val profile = legacy.copy(simPhoneNumber = "+12025550123")
        val preset = carrierPresets.first { it.plmn == "46000" }
        val saved = preset.applyTo(profile)
        assertEquals("cn", saved.simCountryIso)
        assertEquals(saved.simCountryIso, saved.networkCountryIso)
        assertEquals("00", saved.mnc)
        assertEquals(saved.simOperator, saved.networkOperator)
        assertEquals("中国移动", saved.simOperatorName)
        assertEquals("China Mobile", saved.networkOperatorName)
        assertEquals(true, saved.simPresent)
        assertEquals(profile.simPhoneNumber, saved.simPhoneNumber)
        assertEquals(legacy.wifiSsid, saved.wifiSsid)
        assertEquals(saved, HookProfiles.fromJsonStr(saved.toJsonStr()))
    }

    @Test
    fun chinaNumbersUseTheSelectedAllocationAndRecoverTheCity() {
        val options = CarrierNumberOptions(cities = mapOf("北京市" to listOf("1380010"), "上海市" to listOf("1380018")))
        val number = checkNotNull(options.generate("上海市", Random(42)))
        assertTrue(number.matches(Regex("\\+861380018[0-9]{4}")))
        assertEquals("上海市", options.cityFor(number))
        assertNull(options.generate(null))
        assertNull(options.cityFor("+12025550123"))
    }

    @Test
    fun countryGenerationRetainsCountryCodeAndNormalizesEditableNumbers() {
        val canada = PhoneRegion("CA", "1", "5062345678", "[0-9]{10}", "mobile")
        assertTrue(checkNotNull(canada.generate(Random(42))).matches(Regex("\\+150655501[0-9]{2}")))
        val japan = PhoneRegion("JP", "81", "9012345678", "90[0-9]{8}", "mobile")
        assertTrue(checkNotNull(japan.generate(Random(42))).matches(Regex("\\+8190[0-9]{8}")))
        assertTrue(isPhoneNumber("090-1234-5678"))
        assertEquals("+819012345678", normalizePhoneNumber(" +81 (90) 1234-5678 "))
        assertEquals("+12025550123", normalizePhoneNumber(" +١ (۲۰۲) ٥٥٥-٠١٢٣ "))
        assertTrue(isPhoneNumber("+١٢٠٢٥٥٥٠١٢٣"))
        assertFalse(isPhoneNumber("+08123456789"))
        assertFalse(isPhoneNumber("+٠٨١٢٣٤٥٦٧٨٩"))
        assertFalse(isPhoneNumber("12345"))
    }
}
