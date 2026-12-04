package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.BackupSection
import io.github.lecheeel.guise.data.repository.profile.ProfileBackup
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream

class ProfileBackupTest {
    @Test
    fun utf8BackupRoundTripsDeviceScopeProfilesAndOperatorCodes() {
        val configuration = ModuleConfiguration(
            profile = HookProfiles(simOperator = "27401", simOperatorName = "Síminn"),
            scope = AppScope(allowlist = emptySet(), blocklist = setOf("org.example.app")),
            overrides = mapOf("org.example.app" to HookProfiles(language = "zh-CN")),
            device = DeviceProfile(enabled = true, profile = HookProfiles(wifiSsid = "实验室")),
        )
        val output = ByteArrayOutputStream()
        ProfileBackup.write(output, configuration)
        assertEquals(configuration, ProfileBackup.read(output.toByteArray().inputStream()))
    }

    @Test
    fun mergingOverridesKeepsTheImplicitAllowlistOfTheChosenScope() {
        val localProfile = HookProfiles(wifiSsid = "local")
        val importedProfile = HookProfiles(simOperator = "27401")
        val current = ModuleConfiguration(profile = localProfile, overrides = mapOf("org.example.current" to localProfile))
        val imported = ModuleConfiguration(profile = importedProfile, overrides = mapOf("org.example.new" to importedProfile))

        val withLocalScope = ProfileBackup.restore(current, imported, setOf(BackupSection.OVERRIDES), false)
        assertEquals(current.profile, withLocalScope.profile)
        assertEquals(current.overrides + imported.overrides, withLocalScope.overrides)
        assertEquals(current.allowedPackages, withLocalScope.allowedPackages)

        val withImportedScope = ProfileBackup.restore(current, imported, setOf(BackupSection.OVERRIDES, BackupSection.SCOPE), false)
        assertEquals(imported.allowedPackages, withImportedScope.allowedPackages)
        assertEquals(withLocalScope.overrides, withImportedScope.overrides)

        val replace = ProfileBackup.restore(current, imported, BackupSection.entries.toSet(), true)
        assertEquals(imported, replace)
    }

    @Test
    fun boundsAndSchemaRejectMalformedBackups() {
        fun file(version: Int, configuration: String) =
            """{"format":"guise-profile-backup","version":$version,"configuration":$configuration}"""

        assertThrows(IllegalArgumentException::class.java) { ProfileBackup.read(file(2, "{}").byteInputStream()) }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileBackup.read(file(1, """{"scope":{"allowlist":["bad package"]}}""").byteInputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProfileBackup.read(ByteArray(2 * 1024 * 1024 + 1).inputStream())
        }
    }
}
