package io.github.lecheeel.guise.hook.hooker

import io.github.lecheeel.guise.hook.profile.AppHookFeature
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.activeAppHooks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalQueriesTest {
    @Test
    fun contactsCoversUserQualifiedDataLookupsAndPreservesProviderMetadata() {
        val profile = HookProfiles(hideContactQueries = true)
        for (route in listOf("contacts", "raw_contacts", "data", "phone_lookup", "profile")) {
            assertTrue(profile.hidesQuery("0@com.android.contacts", listOf(route, "42")))
        }
        assertFalse(profile.hidesQuery("com.android.contacts", listOf("provider_status")))
        assertFalse(profile.hidesQuery("not@com.android.contacts", listOf("contacts")))
    }

    @Test
    fun mediaControlsAreIndependentAndPreserveDocumentsAndPickerUris() {
        val profile = HookProfiles(hideImageQueries = true, hideAudioQueries = true)
        assertTrue(profile.hidesQuery("media", listOf("external_primary", "images", "media", "42")))
        assertTrue(profile.hidesQuery("media", listOf("A1B2-C3D4", "audio", "artists")))
        assertFalse(profile.hidesQuery("media", listOf("external", "video", "media")))
        assertFalse(profile.hidesQuery("media", listOf("external", "file", "images")))
        assertFalse(profile.hidesQuery("media", listOf("picker", "0", "images")))
        assertFalse(profile.hidesQuery("com.android.providers.media.documents", listOf("document", "images")))
    }

    @Test
    fun profileRoundTripRetainsExplicitFalseWithoutInstallingAHook() {
        val legacy = HookProfiles.fromJsonStr("""{"versionCode":42}""")
        assertEquals(null, legacy.hideContactQueries)
        assertEquals(emptyList<AppHookFeature>(), HookProfiles(hideVideoQueries = false).activeAppHooks())
        val privacy = HookProfiles(hideAudioQueries = false, hideImageQueries = true, hideContactQueries = true)
        assertEquals(privacy, HookProfiles.fromJsonStr(privacy.toJsonStr()))
        assertEquals(listOf(AppHookFeature.PERSONAL_QUERIES), privacy.activeAppHooks())
    }
}
