package io.github.lecheeel.guise

import android.os.Build
import io.github.lecheeel.guise.data.repository.profile.parseBuildFingerprint
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.ui.screen.profile.editor.SystemProfileChanges
import io.github.lecheeel.guise.ui.screen.profile.editor.applySystemProfileSelection
import org.junit.Assert.assertEquals
import org.junit.Test

class BuildFingerprintDeviceTest {
    @Test
    fun localFingerprintCanSupplyTheBuildTupleWithoutReplacingConfiguredIdentity() {
        val source = Build.FINGERPRINT
        val parsed = checkNotNull(parseBuildFingerprint(source))
        assertEquals(Build.BRAND, parsed.brand)
        assertEquals(Build.PRODUCT, parsed.product)
        assertEquals(Build.DEVICE, parsed.device)
        assertEquals(Build.VERSION.RELEASE, parsed.androidRelease)
        assertEquals(Build.ID, parsed.buildId)
        assertEquals(source, parsed.fingerprint)

        val draft = HookProfiles(properties = PropertiesProfile(brand = "Manual brand", manufacturer = "Manual manufacturer"))
        val proposed = applySystemProfileSelection(draft, HookProfiles(properties = parsed))
        val changes = SystemProfileChanges(draft, proposed)
        val selection = HookProfiles.fromJsonStr(changes.selection(changes.defaultSelection).toJsonStr())
        assertEquals(
            proposed.copy(properties = proposed.properties.copy(brand = draft.properties.brand)),
            applySystemProfileSelection(draft, selection),
        )
    }
}
