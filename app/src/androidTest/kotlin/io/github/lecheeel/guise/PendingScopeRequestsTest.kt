package io.github.lecheeel.guise

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.PendingAppReloads
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class PendingScopeRequestsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test.pending.scope.requests.${UUID.randomUUID()}"
    private val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val first = "com.example.first"
    private val second = "com.example.second"
    private val installed = mutableSetOf(first, second)
    private val profile = HookProfiles(versionCode = 42)
    private var configuration = ModuleConfiguration(
        scope = AppScope(allowlist = setOf(first, second)),
        profile = profile,
        device = DeviceProfile(enabled = true),
    )
    private var connected = false
    private val submitted = mutableListOf<Pair<Set<String>, Boolean>>()

    private fun requests(current: () -> ModuleConfiguration = { configuration }) = PendingScopeRequests(
        preferences,
        configuration = current,
        isInstalled = installed::contains,
        submit = { applications, device ->
            if (connected) submitted.add(applications to device)
            connected
        },
    )

    @After
    fun removeTestPreferences() {
        preferences.edit().clear().commit()
        context.deleteSharedPreferences(name)
    }

    @Test
    fun disconnectedDeviceSaveResumesOnceWithANewRequestHandler() = runBlocking {
        requests().onDeviceProfileSaved(wasEnabled = false)
        assertTrue(submitted.isEmpty())
        connected = true
        requests().onFrameworkAvailable()
        requests().onFrameworkAvailable()
        requests().onDeviceProfileSaved(wasEnabled = true)
        assertEquals(listOf(emptySet<String>() to true), submitted)
    }

    @Test
    fun disablingTheDeviceProfileCancelsPendingDelivery() = runBlocking {
        val pending = requests()
        pending.onDeviceProfileSaved(wasEnabled = false)
        configuration = configuration.copy(device = DeviceProfile())
        pending.onDeviceProfileSaved(wasEnabled = true)
        configuration = configuration.copy(device = DeviceProfile(enabled = true))
        connected = true
        requests().onFrameworkAvailable()
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun previouslyEnabledDeviceModeDoesNotCreateARequest() = runBlocking {
        connected = true
        val pending = requests()
        pending.onDeviceProfileSaved(wasEnabled = true)
        pending.onFrameworkAvailable()
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun disconnectedReplayQueuesDeviceScopeAndPreservesExistingAppRequests() = runBlocking {
        configuration = configuration.copy(device = DeviceProfile())
        val pending = requests()
        pending.onAllowlistSaved(setOf(first))
        configuration = configuration.copy(environmentReplay = EnvironmentReplay("record", 1, HookProfiles(latitude = 26.0)))
        pending.onDeviceProfileSaved(wasEnabled = false)
        assertTrue(pending.snapshot().device)
        connected = true
        pending.onFrameworkAvailable()
        pending.onDeviceProfileSaved(wasEnabled = true)
        assertEquals(listOf(setOf(first) to true), submitted)
    }

    @Test
    fun reconnectBatchesAllowlistAndIndividualRequestsWithTheExistingDeviceQueue() = runBlocking {
        preferences.edit().putBoolean("pending_device_scope", true).commit()
        requests().onAllowlistSaved(setOf(first))
        requests().onAppProfileSaved(first)
        requests().onAppProfileSaved(second)
        connected = true
        requests().onFrameworkAvailable()
        requests().onFrameworkAvailable()
        assertEquals(listOf(setOf(first, second) to true), submitted)
    }

    @Test
    fun reconnectDropsUninstalledAppsAndAppsRemovedFromTheAllowlist() = runBlocking {
        requests().onAllowlistSaved(setOf(first, second))
        configuration = configuration.copy(scope = AppScope(allowlist = setOf(first)))
        installed.remove(first)
        connected = true
        requests().onFrameworkAvailable()
        installed.add(first)
        configuration = configuration.copy(scope = AppScope(allowlist = setOf(first, second)))
        requests().onFrameworkAvailable()
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun switchingToBlocklistDropsOldAllowlistRequestsButKeepsExplicitProfiles() = runBlocking {
        requests().onAllowlistSaved(setOf(first))
        requests().onAppProfileSaved(second)
        configuration = configuration.copy(scope = AppScope(mode = ScopeMode.BLOCKLIST))
        connected = true
        requests().onFrameworkAvailable()
        assertEquals(listOf(setOf(second) to false), submitted)
    }

    @Test
    fun aProfileThatWasClearedBeforeReconnectIsNotSubmitted() = runBlocking {
        requests().onAppProfileSaved(first)
        configuration = configuration.copy(profile = HookProfiles.Empty)
        connected = true
        requests().onFrameworkAvailable()
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun productionSavePathsQueueNewlyEffectiveAppsAndAnIndividualProfile() = runBlocking {
        val store = TestProfileStore(ModuleConfiguration(scope = AppScope(allowlist = setOf(first))))
        val pending = requests { store.configuration.value }
        FrameworkClient.saveAppSettings(store, context.packageManager, pending) { store.setDefaultProfile(profile) }
        store.setAppScope(AppScope(allowlist = setOf(first, second)))
        FrameworkClient.saveProfile(store, profile.copy(packageName = second), context.packageManager, pending)
        assertTrue(submitted.isEmpty())
        connected = true
        pending.onFrameworkAvailable()
        assertEquals(listOf(setOf(first, second) to false), submitted)
    }

    private class TestProfileStore(initial: ModuleConfiguration) : ModuleStore.Hooker() {
        override val configuration = MutableStateFlow(initial)
        override val configuredPackages get() = configuration.value.overrides.keys

        override fun set(profiles: HookProfiles) = updateConfiguration {
            it.copy(overrides = it.overrides + (requireNotNull(profiles.packageName) to profiles.copy(packageName = null)))
        }

        override fun setDefaultProfile(profile: HookProfiles) = updateConfiguration { it.copy(profile = profile) }
        override fun setAppScope(scope: AppScope) = updateConfiguration { it.copy(scope = scope) }
        override fun setDeviceProfile(device: DeviceProfile) = updateConfiguration { it.copy(device = device) }
        override fun updateConfiguration(transform: (ModuleConfiguration) -> ModuleConfiguration) {
            configuration.value = transform(configuration.value)
        }

        override fun pendingAppReloads() = PendingAppReloads(0, emptySet())
        override fun synchronize(service: XposedService) = pendingAppReloads()
        override fun completeAppReloads(generation: Long, packages: Set<String>) = Unit
        override fun get(packageName: String) = configuration.value.overrideFor(packageName)
        override fun isEnabled(packageName: String) = configuration.value.effectiveProfile(packageName).isAvailable
    }
}
