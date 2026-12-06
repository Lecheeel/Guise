package io.github.lecheeel.guise.hook.profile

import android.net.NetworkCapabilities
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class AppHookPlanTest {
    @Test
    fun emptyAndSingleFeatureProfilesAvoidUnrelatedHooks() {
        assertEquals(emptyList<AppHookFeature>(), HookProfiles(packageName = "example.app").activeAppHooks())
        assertEquals(listOf(AppHookFeature.PROPERTIES), HookProfiles(properties = PropertiesProfile(model = "Example")).activeAppHooks())
        assertEquals(
            listOf(AppHookFeature.PROPERTIES),
            HookProfiles(properties = PropertiesProfile(androidRelease = "15")).activeAppHooks(),
        )
        assertEquals(
            null,
            HookProfiles.fromJsonStr("""{"properties":{"model":"Legacy"}}""").properties.androidRelease,
        )
        val releaseProfile = HookProfiles(properties = PropertiesProfile(androidRelease = "15"))
        assertEquals("15", HookProfiles.fromJsonStr(releaseProfile.toJsonStr()).properties.androidRelease)
        val hardwareProfile = HookProfiles(properties = PropertiesProfile(board = "board", hardware = "hardware"))
        val decodedHardwareProfile = HookProfiles.fromJsonStr(hardwareProfile.toJsonStr()).properties
        assertEquals("board", decodedHardwareProfile.board)
        assertEquals("hardware", decodedHardwareProfile.hardware)
        assertEquals(listOf(AppHookFeature.PACKAGE_VERSION), HookProfiles(versionCode = 0).activeAppHooks())
        assertEquals(listOf(AppHookFeature.RESOURCES), HookProfiles(nightMode = false).activeAppHooks())
        assertEquals(listOf(AppHookFeature.BATTERY), HookProfiles(batteryLevel = 0).activeAppHooks())
        assertEquals(listOf(AppHookFeature.BATTERY), HookProfiles(batteryLevel = 100).activeAppHooks())
        assertEquals(emptyList<AppHookFeature>(), HookProfiles(batteryLevel = -1).activeAppHooks())
        assertEquals(emptyList<AppHookFeature>(), HookProfiles(batteryLevel = 101).activeAppHooks())
        assertEquals(emptyList<AppHookFeature>(), HookProfiles(allowScreenshots = null).activeAppHooks())
        assertEquals(listOf(AppHookFeature.SCREENSHOTS), HookProfiles(allowScreenshots = true).activeAppHooks())
        assertEquals(listOf(AppHookFeature.SCREENSHOTS), HookProfiles(allowScreenshots = false).activeAppHooks())
        assertEquals(null, HookProfiles.fromJsonStr("""{"batteryLevel":37}""").allowScreenshots)
        assertEquals(
            false,
            HookProfiles.fromJsonStr(HookProfiles(allowScreenshots = false).toJsonStr()).allowScreenshots,
        )
    }

    @Test
    fun buildIdAndDisplayIdRoundTripIndependently() {
        val legacy = HookProfiles.fromJsonStr("""{"properties":{"displayId":"Original display"}}""")
        assertEquals(PropertiesProfile(displayId = "Original display"), legacy.properties)
        val updated = legacy.copy(properties = legacy.properties.copy(buildId = "BUILD-123"))
        assertEquals(updated, HookProfiles.fromJsonStr(updated.toJsonStr()))
        val idOnly = HookProfiles(properties = PropertiesProfile(buildId = "BUILD-123"))
        assertEquals(listOf(AppHookFeature.PROPERTIES), idOnly.activeAppHooks())
        assertEquals(idOnly, HookProfiles.fromJsonStr(idOnly.toJsonStr()))
    }

    @Test
    fun languageInstallsProcessDefaultsAndPreservesLegacyLocaleIdentifiers() {
        assertEquals(
            listOf(AppHookFeature.LOCALE, AppHookFeature.RESOURCES),
            HookProfiles(language = "zh_TW_#Hant").activeAppHooks(),
        )
        assertEquals("zh-Hant-TW", profileLocale("zh_TW_#Hant").toLanguageTag())
        assertEquals("sr-Latn-RS", profileLocale("sr-Latn-RS").toLanguageTag())
        assertEquals("en-US", profileLocale("en_US").toLanguageTag())
        assertEquals("en-POSIX", profileLocale("en__POSIX").toLanguageTag())
        val japanese = profileLocale("ja_JP_JP_#u-ca-japanese")
        assertEquals("japanese", japanese.getUnicodeLocaleType("ca"))
        assertEquals("JP", japanese.variant)
    }

    @Test
    fun versionCodeKeepsLegacyValuesAndRoundTripsAFullLong() {
        val legacy = HookProfiles.fromJsonStr("""{"versionName":"legacy","versionCode":-1}""")
        assertEquals(legacy, HookProfiles(versionName = "legacy", versionCode = -1L))
        val profile = legacy.copy(versionCode = Long.MAX_VALUE)
        assertEquals(profile, HookProfiles.fromJsonStr(profile.toJsonStr()))
        assertEquals(listOf(AppHookFeature.PACKAGE_VERSION), profile.activeAppHooks())
    }

    @Test
    fun preservesFeaturesImpliedByExistingProfileValues() {
        assertEquals(listOf(AppHookFeature.CELLS, AppHookFeature.CARRIER), HookProfiles(simOperator = "310260").activeAppHooks())
        assertEquals(listOf(AppHookFeature.CARRIER), HookProfiles(simPresent = false).activeAppHooks())
        assertEquals(listOf(AppHookFeature.CELLS), HookProfiles(disableCellLocation = true).activeAppHooks())
        assertEquals(listOf(AppHookFeature.NETWORK, AppHookFeature.WIFI),
            HookProfiles(networkType = NetworkCapabilities.TRANSPORT_WIFI).activeAppHooks())
        assertEquals(listOf(AppHookFeature.LOCATION, AppHookFeature.SECURE_SETTINGS),
            HookProfiles(latitude = 0.0).activeAppHooks())
    }

    @Test
    fun installsOnlyConfiguredIdentifierHooks() {
        assertEquals(
            listOf(AppHookFeature.DEVICE_IDENTIFIERS),
            HookProfiles(imei = "490154203237518").activeAppHooks(),
        )
        assertEquals(
            listOf(AppHookFeature.AD_IDENTIFIERS),
            HookProfiles(gaid = "38400000-8cf0-11bd-b23e-10b96e4ef00d").activeAppHooks(),
        )
        assertEquals(
            listOf(AppHookFeature.PROPERTIES, AppHookFeature.DEVICE_IDENTIFIERS),
            HookProfiles(serialNumber = "SN-1234").activeAppHooks(),
        )
        assertEquals(
            listOf(AppHookFeature.DEVICE_IDENTIFIERS),
            HookProfiles(bluetoothMac = "02:11:22:33:44:55").activeAppHooks(),
        )
    }

    @Test
    fun appRuntimeConfigurationAppliesDeviceIdentifiersAndKeepsAppOverrides() {
        val packageName = "com.example.target"
        val configuration = AppRuntimeConfiguration(
            scope = AppScope(allowlist = setOf(packageName)),
            overrides = mapOf(packageName to HookProfiles(gaid = "app-value")),
            device = DeviceProfile(
                enabled = true,
                profile = HookProfiles(imei = "490154203237518", gaid = "device-value"),
            ),
        )

        assertEquals(false, configuration.forPackage("com.example.other").isAvailable)
        assertEquals("490154203237518", configuration.forPackage(packageName).imei)
        assertEquals("app-value", configuration.forPackage(packageName).gaid)
        assertEquals(HookProfiles.Empty, DeviceProfile().active)
    }
}
