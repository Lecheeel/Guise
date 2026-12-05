package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.MAX_BUILD_FINGERPRINT_LENGTH
import io.github.lecheeel.guise.data.repository.profile.parseBuildFingerprint
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.ui.screen.profile.editor.SystemProfileChanges
import io.github.lecheeel.guise.ui.screen.profile.editor.applySystemProfileSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuildFingerprintTest {
    private val fingerprint = "Sample/fixture_global/fixture:16/AB1.234567.001/12.3.4:user/release-keys,other"

    @Test
    fun parsesTheBuildTupleWithItsOriginalCaseAndFingerprint() {
        assertEquals(
            PropertiesProfile(
                brand = "Sample", manufacturer = null, product = "fixture_global", device = "fixture",
                androidRelease = "16", buildId = "AB1.234567.001", fingerprint = fingerprint,
            ),
            parseBuildFingerprint(" \n$fingerprint\r\n"),
        )
    }

    @Test
    fun rejectsIncompleteMalformedAndOversizedValues() {
        val invalid = listOf(
            "", "unknown", "https://$fingerprint", fingerprint.substringBeforeLast('/'),
            fingerprint.replace("fixture:16", "fixture/16"),
            fingerprint.replace(":user", "/user"),
            fingerprint.replace("fixture_global", ""), fingerprint.replace("16", "1 6"),
            fingerprint.replace("Sample", "ブランド"), fingerprint.replace("12.3.4", "12\n4"),
            fingerprint.padEnd(MAX_BUILD_FINGERPRINT_LENGTH + 1, ' '),
        )
        for (value in invalid) assertNull(value, parseBuildFingerprint(value))
    }

    @Test
    fun selectionPreservesExistingFieldsAndDoesNotInferAnOemFromTheBrand() {
        val original = HookProfiles(
            properties = PropertiesProfile(buildId = "My build", model = "My model", displayId = "My display"),
            fontScale = 1.3f,
        )
        val parsed = HookProfiles(properties = checkNotNull(parseBuildFingerprint(fingerprint)))
        val changes = SystemProfileChanges(original, applySystemProfileSelection(original, parsed))
        val selected = HookProfiles.fromJsonStr(changes.selection(changes.defaultSelection).toJsonStr())
        val applied = applySystemProfileSelection(original, selected)
        assertEquals(
            original.copy(properties = original.properties.copy(
                brand = "Sample", product = "fixture_global", device = "fixture",
                androidRelease = "16", fingerprint = fingerprint,
            )),
            applied,
        )
        val buildOnly = changes.selection(intArrayOf(R.string.android_build_id))
        assertEquals(applied.copy(properties = applied.properties.copy(buildId = "AB1.234567.001")),
            applySystemProfileSelection(applied, buildOnly))
    }
}
