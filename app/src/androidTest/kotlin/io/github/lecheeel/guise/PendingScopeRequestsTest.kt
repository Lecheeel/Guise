package io.github.lecheeel.guise

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.PendingAppReloads
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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
    private val deviceScopes = setOf(DeviceServiceScope.SYSTEM, DeviceServiceScope.PHONE, DeviceServiceScope.XIAOMI_FUSED)
    private val bluetoothScope = setOf(DeviceServiceScope.ANDROID_BLUETOOTH)
    private val systemScope = setOf(DeviceServiceScope.SYSTEM)
    private val phoneScope = setOf(DeviceServiceScope.PHONE)
    private val fusedScope = setOf(DeviceServiceScope.XIAOMI_FUSED)
    private val batteryProfile = DeviceProfile(true, HookProfiles(batteryLevel = 37))
    private val combinedProfile = DeviceProfile(true, HookProfiles(latitude = 1.0, mobileNetType = 13))
    private var configuration = ModuleConfiguration(
        scope = AppScope(allowlist = setOf(first, second)),
        profile = profile,
    )
    private var connected = false
    private val submitted = mutableListOf<Pair<Set<String>, Set<String>>>()
    private val approvedDevicePackages = mutableSetOf<String>()
    private val requestedPackages = mutableSetOf<String>()

    private fun requests(current: () -> ModuleConfiguration = { configuration }) = PendingScopeRequests(
        preferences,
        configuration = current,
        isInstalled = installed::contains,
        resolveDeviceScopes = { it.intersect(deviceScopes + bluetoothScope) },
        approvedScopes = { approvedDevicePackages },
        submit = { applications, device ->
            if (connected) submitted.add(applications to device)
            connected
        },
        requestedScopes = { requestedPackages },
    )

    @After
    fun removeTestPreferences() {
        preferences.edit().clear().commit()
        context.deleteSharedPreferences(name)
    }

    @Test
    fun disconnectedBatterySaveSubmitsSystemOnceThroughARecreatedHandler() = runBlocking {
        val store = TestProfileStore(configuration)
        val pending = requests { store.configuration.value }
        FrameworkClient.saveAppSettings(store, context.packageManager, pending) { store.setDeviceProfile(batteryProfile) }
        assertTrue(pending.snapshot().device)
        assertTrue(submitted.isEmpty())
        connected = true
        val reopened = requests { store.configuration.value }
        reopened.onFrameworkAvailable()
        reopened.onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope), submitted)
        assertTrue(reopened.snapshot().device)
        approvedDevicePackages += systemScope
        reopened.onFrameworkAvailable()
        assertFalse(reopened.snapshot().device)
    }

    @Test
    fun disablingTheDeviceProfileCancelsPendingDelivery() = runBlocking {
        val pending = requests()
        configuration = configuration.copy(device = batteryProfile)
        pending.onFrameworkAvailable()
        assertTrue(pending.snapshot().device)
        configuration = configuration.copy(device = batteryProfile.copy(enabled = false))
        connected = true
        requests().onFrameworkAvailable()
        assertFalse(pending.snapshot().device)
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun enabledProfileWithoutDeviceFieldsDoesNotCreateARequest() = runBlocking {
        configuration = configuration.copy(device = DeviceProfile(true, HookProfiles(language = "ja")))
        connected = true
        requests().onFrameworkAvailable()
        assertTrue(submitted.isEmpty())
    }

    @Test
    fun editingAnEnabledProfileRequestsOnlyNewServices() = runBlocking {
        val store = TestProfileStore(configuration.copy(device = batteryProfile))
        val pending = requests { store.configuration.value }
        connected = true
        pending.onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope), submitted)
        approvedDevicePackages += systemScope
        pending.onFrameworkAvailable()
        val carrier = batteryProfile.profile.copy(mobileNetType = 13)
        FrameworkClient.saveAppSettings(store, context.packageManager, pending) {
            store.setDeviceProfile(DeviceProfile(true, carrier))
        }
        FrameworkClient.saveAppSettings(store, context.packageManager, pending) {
            store.setDeviceProfile(DeviceProfile(true, carrier.copy(mobileNetType = 20, batteryLevel = 81)))
        }
        FrameworkClient.saveAppSettings(store, context.packageManager, pending) {
            store.setDeviceProfile(DeviceProfile(true, carrier.copy(latitude = 0.0)))
        }
        assertEquals(listOf(emptySet<String>() to systemScope, emptySet<String>() to phoneScope,
            emptySet<String>() to fusedScope), submitted)
    }

    @Test
    fun deniedManualRequestStaysPendingAndRetriesOnceApproved() = runBlocking {
        configuration = configuration.copy(device = batteryProfile)
        connected = true
        val pending = requests()
        pending.onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope), submitted)
        assertTrue(pending.snapshot().device)
        pending.onFrameworkAvailable()
        assertEquals(1, submitted.size)
        approvedDevicePackages += systemScope
        pending.onFrameworkAvailable()
        assertFalse(pending.snapshot().device)
        configuration = configuration.copy(device = batteryProfile.copy(profile = batteryProfile.profile.copy(mobileNetType = 13)))
        pending.onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope, emptySet<String>() to phoneScope), submitted)
    }

    @Test
    fun replayReusesAnOutstandingManualRequestForTheSameService() = runBlocking {
        configuration = configuration.copy(device = batteryProfile)
        connected = true
        requests().onFrameworkAvailable()
        configuration = configuration.copy(environmentReplay = satelliteReplay())
        requests().onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope), submitted)
    }

    @Test
    fun disconnectedReplayQueuesDeviceScopeAndPreservesExistingAppRequests() = runBlocking {
        configuration = configuration.copy(device = DeviceProfile())
        val pending = requests()
        pending.onAllowlistSaved(setOf(first))
        configuration = configuration.copy(environmentReplay = satelliteReplay())
        pending.onFrameworkAvailable()
        assertTrue(pending.snapshot().device)
        connected = true
        requests().onFrameworkAvailable()
        pending.onFrameworkAvailable()
        assertEquals(listOf(setOf(first) to systemScope), submitted)
    }

    @Test
    fun replayScopeOnReconnectFollowsTheLatestRecord() = runBlocking {
        configuration = configuration.copy(device = DeviceProfile(), environmentReplay = satelliteReplay())
        val pending = requests()
        pending.onFrameworkAvailable()
        assertTrue(pending.snapshot().device)
        configuration = configuration.copy(environmentReplay = carrierReplay())
        connected = true
        requests().onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to phoneScope), submitted)
    }

    @Test
    fun switchingRecordsOnlySubmitsAdditionalScopesWithinTheSameSession() = runBlocking {
        configuration = configuration.copy(device = DeviceProfile(), environmentReplay = satelliteReplay())
        connected = true
        val pending = requests()
        pending.onFrameworkAvailable()
        configuration = configuration.copy(environmentReplay = carrierReplay())
        requests().onFrameworkAvailable()
        configuration = configuration.copy(environmentReplay = satelliteReplay())
        requests().onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope, emptySet<String>() to phoneScope), submitted)
    }

    @Test
    fun bluetoothReplayQueuesOnlyTheInstalledBluetoothServiceAndKeepsManualScopesSeparate() = runBlocking {
        val pending = requests()
        configuration = configuration.copy(device = combinedProfile, environmentReplay = EnvironmentReplay(
            "bluetooth", 3, HookProfiles.Empty, sessionId = "session", bluetooth = emptyList(),
        ))
        pending.onFrameworkAvailable()
        assertTrue(submitted.isEmpty())
        connected = true
        requests().onFrameworkAvailable()
        pending.onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to bluetoothScope), submitted)
        configuration = configuration.copy(environmentReplay = null)
        pending.onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to bluetoothScope, emptySet<String>() to deviceScopes), submitted)
    }

    @Test
    fun manualDeviceRequestResumesAfterReplayStops() = runBlocking {
        val pending = requests()
        configuration = configuration.copy(device = combinedProfile, environmentReplay = satelliteReplay())
        connected = true
        requests().onFrameworkAvailable()
        assertTrue(pending.snapshot().device)
        assertEquals(listOf(emptySet<String>() to systemScope), submitted)
        configuration = configuration.copy(environmentReplay = null)
        pending.onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope, emptySet<String>() to (phoneScope + fusedScope)), submitted)
        approvedDevicePackages += systemScope + phoneScope + fusedScope
        pending.onFrameworkAvailable()
        assertFalse(pending.snapshot().device)
    }

    @Test
    fun aNewSessionCanRequestScopesEvenWhenItReplaysTheSameRecord() = runBlocking {
        configuration = configuration.copy(device = DeviceProfile(), environmentReplay = satelliteReplay())
        connected = true
        requests().onFrameworkAvailable()
        // Simulate losing the stop callback after the configuration was saved.
        configuration = configuration.copy(environmentReplay = satelliteReplay().copy(sessionId = "new-session"))
        requests().onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope, emptySet<String>() to systemScope), submitted)
    }

    @Test
    fun oldPendingDevicePreferenceRecoversAsReplayOnUpgrade() = runBlocking {
        preferences.edit().putBoolean("pending_device_scope", true).commit()
        configuration = configuration.copy(
            device = DeviceProfile(), environmentReplay = satelliteReplay().copy(sessionId = null),
        )
        connected = true
        requests().onFrameworkAvailable()
        assertEquals(listOf(emptySet<String>() to systemScope), submitted)
    }

    @Test
    fun reconnectBatchesAllowlistAndIndividualRequestsWithTheExistingDeviceQueue() = runBlocking {
        configuration = configuration.copy(device = combinedProfile)
        preferences.edit().putBoolean("pending_device_scope", true).commit()
        requests().onAllowlistSaved(setOf(first))
        requests().onAppProfileSaved(first)
        requests().onAppProfileSaved(second)
        connected = true
        requests().onFrameworkAvailable()
        requests().onFrameworkAvailable()
        assertEquals(listOf(setOf(first, second) to (systemScope + phoneScope + fusedScope)), submitted)
    }

    @Test
    fun requestsRemainVisibleAfterPartialApprovalAndRepeatedSaves() = runBlocking {
        connected = true
        val pending = requests()
        pending.onAllowlistSaved(setOf(first, second))
        assertEquals(listOf(first, second), pending.snapshot().submittedApplications)

        approvedDevicePackages += first
        pending.onScopeUpdated()
        val reopened = requests()
        reopened.onAppProfileSaved(first)
        reopened.onAppProfileSaved(second)
        reopened.onFrameworkAvailable()
        assertEquals(listOf(second), reopened.snapshot().applications)
        assertEquals(listOf(second), reopened.snapshot().submittedApplications)
        assertEquals(listOf(setOf(first, second) to emptySet<String>()), submitted)

        approvedDevicePackages += second
        reopened.onScopeUpdated()
        assertTrue(reopened.snapshot().applications.isEmpty())
    }

    @Test
    fun reportedRejectionSurvivesReopenAndRetrySkipsLiveOrApprovedPackages() = runBlocking {
        configuration = configuration.copy(device = combinedProfile)
        connected = true
        val pending = requests()
        pending.onAllowlistSaved(setOf(first, second))
        approvedDevicePackages += first
        requestedPackages += systemScope + fusedScope
        pending.onRequestUnapproved(setOf(second) + deviceScopes)

        val reopened = requests()
        reopened.onFrameworkAvailable()
        val status = reopened.snapshot()
        assertEquals(listOf(second), status.applications)
        assertTrue(status.submittedApplications.isEmpty())
        assertEquals((setOf(second) + phoneScope).sorted(), status.unapproved)
        assertEquals(deviceScopes.sorted(), status.devicePackages)
        assertEquals((systemScope + fusedScope).sorted(), status.submittedDevicePackages)
        assertEquals(1, submitted.size)

        assertTrue(reopened.retryRequests())
        assertEquals(setOf(second) to phoneScope, submitted.last())
        assertEquals(emptyList<String>(), reopened.snapshot().unapproved)
        assertEquals(listOf(second), reopened.snapshot().submittedApplications)
        approvedDevicePackages += setOf(second) + deviceScopes
        reopened.onScopeUpdated()
        assertFalse(reopened.retryRequests())
    }

    @Test
    fun retryDuringReplayDefersDeviceOnlyScopesAndClearsOldReplayResultsWhenItStops() = runBlocking {
        configuration = configuration.copy(device = combinedProfile, environmentReplay = satelliteReplay())
        connected = true
        val pending = requests()
        pending.onFrameworkAvailable()
        pending.onRequestUnapproved(systemScope)
        assertEquals(systemScope.sorted(), pending.snapshot().unapproved)
        assertEquals((phoneScope + fusedScope).sorted(), pending.snapshot().deferredDevicePackages)
        assertTrue(pending.retryRequests())
        assertEquals(emptySet<String>() to systemScope, submitted.last())

        configuration = configuration.copy(device = DeviceProfile(), environmentReplay = carrierReplay().copy(sessionId = "replay-only"))
        pending.onFrameworkAvailable()
        pending.onRequestUnapproved(phoneScope)
        assertEquals(phoneScope.sorted(), pending.snapshot().unapproved)
        configuration = configuration.copy(environmentReplay = null)
        pending.onFrameworkAvailable()
        assertTrue(pending.snapshot().unapproved.isEmpty())
        val submissions = submitted.size
        configuration = configuration.copy(environmentReplay = carrierReplay().copy(sessionId = "new-replay"))
        pending.onFrameworkAvailable()
        assertEquals(submissions + 1, submitted.size)
        assertEquals(emptySet<String>() to phoneScope, submitted.last())
    }

    @Test
    fun existingApprovalIsReusedInTheConnectedFramework() = runBlocking<Unit> {
        val selected = InstrumentationRegistry.getArguments().getString("alreadyApprovedScope")
        assumeTrue(!selected.isNullOrBlank())
        val packageName = checkNotNull(selected)
        val service = withTimeout(10_000) { FrameworkClient.synchronizedServiceState.filterNotNull().first() }
        val original = service.scope.toSet()
        assertTrue(packageName in original)
        repeat(3) { FrameworkClient.requestScope(setOf(packageName)) }
        assertFalse(packageName in FrameworkClient.requestedPackages.value)
        assertEquals(original, service.scope.toSet())
    }

    @Test
    fun reconnectUsesApprovedScopesAndMarksOnlyNewApplicationsAsSubmitted() = runBlocking {
        val pending = requests()
        pending.onAllowlistSaved(setOf(first))
        assertEquals(listOf(first), pending.snapshot().applications)
        assertTrue(pending.snapshot().submittedApplications.isEmpty())
        approvedDevicePackages += first
        connected = true
        requests().onAppProfileSaved(second)
        assertEquals(listOf(setOf(second) to emptySet<String>()), submitted)
        assertEquals(listOf(second), pending.snapshot().submittedApplications)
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
        assertEquals(listOf(setOf(second) to emptySet<String>()), submitted)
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
        assertEquals(listOf(setOf(first, second) to emptySet<String>()), submitted)
    }

    private fun satelliteReplay() = EnvironmentReplay("satellites", 1, HookProfiles.Empty,
        satellites = emptyList(), sessionId = "session")

    private fun carrierReplay() = EnvironmentReplay("carrier", 2, HookProfiles(simOperator = "00101"),
        sessionId = "session")

    private class TestProfileStore(initial: ModuleConfiguration) : ModuleStore.Hooker() {
        override val configuration = MutableStateFlow(initial)
        override val configuredPackages get() = configuration.value.overrides.keys

        override fun set(profiles: HookProfiles) = updateConfiguration {
            it.copy(overrides = it.overrides + (requireNotNull(profiles.packageName) to profiles.copy(packageName = null)))
        }

        override fun setDefaultProfile(profile: HookProfiles) = updateConfiguration { it.copy(profile = profile) }
        override fun setAppScope(scope: AppScope) = updateConfiguration { it.copy(scope = scope) }
        override fun setDeviceProfile(device: DeviceProfile) = updateConfiguration { it.copy(device = device) }
        override fun setVirtualCamera(session: VirtualCameraSession?) = updateConfiguration { it.copy(virtualCamera = session) }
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
