package io.github.lecheeel.guise

import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.CarrierCatalog
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.isPhoneNumber
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.ui.screen.profile.editor.DeviceCellProfileItems
import io.github.lecheeel.guise.ui.screen.profile.editor.DeviceProfileItems
import io.github.lecheeel.guise.ui.screen.profile.editor.DeviceIdentityProfileItems
import io.github.lecheeel.guise.ui.screen.profile.editor.DeviceSystemProfileItems
import io.github.lecheeel.guise.ui.screen.profile.editor.IdentityReviseItems
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileEditorSection
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseHeader
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfilesReviseItemsDef
import io.github.lecheeel.guise.ui.screen.profile.editor.applyRandomValues
import io.github.lecheeel.guise.ui.screen.profile.editor.applyTemplate
import io.github.lecheeel.guise.ui.screen.profile.editor.profileFieldSearchKey
import io.github.lecheeel.guise.ui.screen.profile.editor.randomProfileSection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ProfileFieldIndexTest {
    @Test
    fun randomValuesConfigureEachGroupAndKeepOtherDraftFields() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val assets = context.assets
        val catalog = DeviceCatalog(context)
        val seed = Random(42)
        val start = HookProfiles(
            packageName = "test.profile",
            simPresent = false,
            simOperator = "46001",
            imsi = "001010123456789",
            disableWifiLocation = true,
            disableCellLocation = true,
            properties = PropertiesProfile(
                brand = "Guise",
                manufacturer = "Guise",
                hardware = "ranchu",
                fingerprint = "Guise/guise_phone_1/guise_phone_1:15/ID/123:userdebug/test-keys",
                customProperties = mapOf("ro.example.test" to "keep", "ro.build.fingerprint" to "Guise", "ro.product.brand" to "Guise"),
            ),
            batteryLevel = 47,
            versionCode = 123,
        )
        val groups = ProfilesReviseItemsDef + DeviceProfileItems + DeviceIdentityProfileItems +
            DeviceCellProfileItems + DeviceSystemProfileItems
        for (group in groups) {
            val header = group.filterIsInstance<ProfileReviseHeader>().single()
            val entries = group.filterIsInstance<ProfileReviseEditor>()
            val fields = entries.filterIsInstance<ProfileReviseEditor.Editor<*>>()
            val section = ProfileEditorSection(header, entries, emptyList())
            val generated = randomProfileSection(header.title, assets, catalog, start.simOperator, seed)
            val draft = section.applyRandomValues(start, generated)
            for (field in fields) {
                if (header.title != R.string.system_properties && field.title != R.string.profile_hide_wifi &&
                    field.title != R.string.profile_hide_cell
                ) {
                    assertTrue("Field ${field.title}", field.isEdited(draft))
                }
            }
            assertEquals(start.packageName, draft.packageName)
            if (header.title != R.string.profile_battery) assertEquals(start.batteryLevel, draft.batteryLevel)
            if (header.title != R.string.app_info) assertEquals(start.versionCode, draft.versionCode)
            assertEquals("keep", draft.properties.customProperties["ro.example.test"])
            when (header.title) {
                R.string.system_properties -> {
                    val props = draft.properties
                    val row = catalog.search(props.brand, checkNotNull(props.model), 0).devices
                        .first { it.model == props.model && it.codename == props.device }
                    assertEquals(row.identity().copy(customProperties = mapOf("ro.example.test" to "keep")), props)
                    assertFalse(props.brand.equals("Guise", ignoreCase = true))
                }
                R.string.profile_carrier_title -> {
                    assertEquals(draft.simOperator, draft.networkOperator)
                    assertEquals(draft.simCountryIso, draft.networkCountryIso)
                    val country = checkNotNull(draft.simCountryIso)
                    assertTrue(CarrierCatalog.load(assets).presetsFor(country).any { it.plmn == draft.simOperator })
                    assertTrue(checkNotNull(draft.imsi).startsWith(checkNotNull(draft.simOperator)))
                    assertTrue(isPhoneNumber(checkNotNull(draft.simPhoneNumber)))
                    assertEquals(if (R.string.profile_sim_present in fields.map { it.title }) true else start.simPresent, draft.simPresent)
                }
                R.string.network_info, R.string.device_profile_wifi -> assertFalse(draft.disableWifiLocation)
                R.string.base_station -> assertFalse(draft.disableCellLocation)
                R.string.location -> {
                    assertTrue(draft.disableWifiLocation)
                    assertTrue(draft.disableCellLocation)
                }
                R.string.identity, R.string.device_profile_identifiers -> {
                    assertTrue(checkNotNull(draft.imsi).startsWith(checkNotNull(start.simOperator)))
                }
            }
        }
    }

    @Test
    fun supportedSectionsHaveUniqueRestorableEditorsAndSearchWorksOffline() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val appGroups = ProfilesReviseItemsDef
        val deviceGroups = DeviceProfileItems + DeviceIdentityProfileItems + DeviceCellProfileItems + DeviceSystemProfileItems
        val appEditors = appGroups.flatten().filterIsInstance<ProfileReviseEditor>()
        val deviceEditors = deviceGroups.flatten().filterIsInstance<ProfileReviseEditor>()
        assertEquals(appEditors.size, appEditors.distinctBy { it.title }.size)
        assertEquals(deviceEditors.size, deviceEditors.distinctBy { it.title }.size)
        assertTrue(appEditors.containsAll(deviceEditors))
        val privacyTitles = setOf(
            R.string.profile_hide_contact_queries,
            R.string.profile_hide_image_queries,
            R.string.profile_hide_video_queries,
            R.string.profile_hide_audio_queries,
        )
        val privacyEditors = appEditors.filterIsInstance<ProfileReviseEditor.Editor<*>>().filter { it.title in privacyTitles }
        assertEquals(privacyTitles, privacyEditors.map { it.title }.toSet())
        assertTrue(deviceEditors.none { it.title in privacyTitles })
        val identityTitles = setOf(
            R.string.identifier_imei,
            R.string.identifier_meid,
            R.string.identifier_imsi,
            R.string.identifier_iccid,
            R.string.ssaid,
            R.string.identifier_gaid,
            R.string.identifier_oaid,
            R.string.identifier_msa_aaid,
            R.string.identifier_serial_number,
            R.string.identifier_bluetooth_mac,
        )
        assertTrue(identityTitles.all { title -> appEditors.any { it.title == title } })
        assertTrue(identityTitles.all { title -> deviceEditors.any { it.title == title } })

        val invalidIdentifiers = HookProfiles(
            imei = "bad-imei",
            meid = "bad-meid",
            imsi = "imsi",
            iccid = "iccid",
            gaid = "ad id",
            oaid = "oaid with whitespace",
            msaAaid = "aaid with whitespace",
            serialNumber = "serial\nnumber",
            bluetoothMac = "invalid-mac",
        )
        assertEquals(HookProfiles.Empty, IdentityReviseItems.drop(1).filterIsInstance<ProfileReviseEditor.Editor<*>>()
            .applyTemplate(HookProfiles.Empty, invalidIdentifiers))
        val template = BuiltInProfileTemplate.PERSONAL_QUERY_PRIVACY.profile
        assertEquals(template, privacyEditors.applyTemplate(HookProfiles.Empty, template))

        val configured = HookProfiles(
            wifiSsid = "A network",
            simPresent = false,
            disableCellLocation = true,
            allowScreenshots = false,
            properties = PropertiesProfile(
                androidRelease = "15", board = "board", hardware = "hardware",
                buildId = "BUILD-123", displayId = "My display",
            ),
        )
        val indexed = appGroups.map { group ->
            val header = group.filterIsInstance<ProfileReviseHeader>().single()
            val editors = group.filterIsInstance<ProfileReviseEditor>()
            ProfileEditorSection(header, editors, editors.map {
                profileFieldSearchKey("${resources.getString(header.title)} ${resources.getString(it.title)}")
            })
        }
        fun matching(text: String, configuredOnly: Boolean = false) = indexed.flatMap { section ->
            val terms = profileFieldSearchKey(text).split(' ').filter { it.isNotEmpty() }
            section.matching(configured, terms, configuredOnly).map { it.title }
        }
        assertEquals(listOf(R.string.density_dpi), matching("ＤＰＩ"))
        assertEquals(listOf(R.string.profile_cell_lac_tac), matching("lac/tac"))
        assertTrue(R.string.profile_carrier_preset in matching(resources.getString(R.string.profile_carrier_preset)))
        for (title in privacyTitles) assertEquals(listOf(title), matching(resources.getString(title)))
        assertEquals(
            listOf(R.string.profile_allow_screenshots),
            matching(resources.getString(R.string.profile_allow_screenshots)),
        )
        assertEquals(
            listOf(R.string.android_release_string),
            matching(resources.getString(R.string.android_release_string), configuredOnly = true),
        )
        assertEquals(
            listOf(R.string.build_board),
            matching(resources.getString(R.string.build_board), configuredOnly = true),
        )
        assertEquals(
            listOf(R.string.build_hardware),
            matching(resources.getString(R.string.build_hardware), configuredOnly = true),
        )
        assertEquals(
            listOf(R.string.android_build_id),
            matching(resources.getString(R.string.android_build_id), configuredOnly = true),
        )
        assertEquals(
            listOf(R.string.build_display_id),
            matching(resources.getString(R.string.build_display_id), configuredOnly = true),
        )
        val buildIdEditor = appEditors.filterIsInstance<ProfileReviseEditor.Editor<*>>().single { it.title == R.string.android_build_id }
        val previousDraft = HookProfiles(properties = PropertiesProfile(displayId = "Keep my display"))
        assertEquals(
            previousDraft.copy(properties = previousDraft.properties.copy(buildId = "BUILD-123")),
            listOf(buildIdEditor).applyTemplate(previousDraft, configured),
        )
        assertFalse(R.string.profile_carrier_preset in matching("", configuredOnly = true))
        assertEquals(
            setOf(
                R.string.profile_wifi_ssid,
                R.string.profile_sim_present,
                R.string.profile_hide_cell,
                R.string.profile_allow_screenshots,
                R.string.android_build_id,
                R.string.build_display_id,
                R.string.android_release_string,
                R.string.build_board,
                R.string.build_hardware,
            ),
            matching("", configuredOnly = true).toSet(),
        )
    }
}
