package io.github.lecheeel.guise

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.FrameworkActivityLog
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.client.FrameworkEventKind
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.client.ProfileSyncPhase
import io.github.lecheeel.guise.client.ReloadFailureStage
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.PendingAppReloads
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.IOException
import java.util.UUID

class FrameworkRecoveryTest {
    @Test
    fun retryWhileDisconnectedPreservesPendingWork() = runBlocking<Unit> {
        assumeFalse(ModuleStatus.isModuleActive)
        withFixture("com.example.pending") { fixture ->
            val before = fixture.store.pendingAppReloads()
            assertEquals(ProfileApplyStatus.WAITING_FOR_FRAMEWORK,
                FrameworkClient.retryPendingProfiles(fixture.store, fixture.context.packageManager, null))
            assertEquals(before, fixture.store.pendingAppReloads())
        }
    }

    @Test
    fun transientSyncFailureRetriesAutomaticallyInTheSameConnection() = withRunningTarget { fixture, service, packageName ->
        fixture.failProfileReads = 1
        FrameworkClient.onFrameworkConnected(fixture.store, fixture.context.packageManager, service)
        assertEquals(0, fixture.failProfileReads)
        assertEquals(ProfileSyncPhase.READY, fixture.reader.snapshot().sync)
        assertEquals(PendingAppReloads(12, emptySet()), fixture.store.pendingAppReloads())
        val events = withTimeout(5_000) { fixture.log.events.first { rows ->
            rows.any { row -> row.reloadDetails.any { it.processName == packageName } }
        } }
        assertEquals(1, events.count { it.kind == FrameworkEventKind.PROFILE_SYNC_FAILED })
    }

    @Test
    fun diagnosticRetryRecoversSyncAndRetainsACompletionItCannotSave() = withRunningTarget { fixture, service, _ ->
        fixture.failProfileReads = 2
        FrameworkClient.onFrameworkConnected(fixture.store, fixture.context.packageManager, service)
        assertEquals(ProfileSyncPhase.FAILED, fixture.reader.snapshot().sync)
        val pending = fixture.store.pendingAppReloads()
        assertEquals(1, pending.packages.size)

        fixture.failJournalCommit = true
        assertEquals(ProfileApplyStatus.RELOAD_CONFIRMATION_FAILED, fixture.reader.retryPendingProfiles(service))
        assertEquals(ProfileSyncPhase.READY, fixture.reader.snapshot().sync)
        assertEquals(pending, fixture.store.pendingAppReloads())
        val failure = withTimeout(5_000) {
            fixture.log.events.first { it.firstOrNull()?.reloadFailureStage == ReloadFailureStage.UPDATE_PENDING_WORK }.first()
        }
        assertEquals(1, failure.remaining)
        assertTrue(failure.isProblem)

        fixture.failJournalCommit = false
        assertEquals(ProfileApplyStatus.HOT_RELOADED, fixture.reader.retryPendingProfiles(service))
        assertEquals(PendingAppReloads(12, emptySet()), fixture.store.pendingAppReloads())
        withTimeout(5_000) { fixture.log.events.first { it.firstOrNull()?.let { row -> row.count >= 1 && row.remaining == 0 } == true } }
    }

    private fun withRunningTarget(block: suspend (RecoveryFixture, XposedService, String) -> Unit) = runBlocking<Unit> {
        val requested = InstrumentationRegistry.getArguments().getString("reloadTarget")
        assumeTrue(!requested.isNullOrBlank())
        val packageName = checkNotNull(requested)
        val service = withTimeout(10_000) { FrameworkClient.synchronizedServiceState.filterNotNull().first() }
        assertTrue(packageName in service.scope)
        withFixture(packageName) { fixture ->
            val manager = fixture.context.packageManager
            val uid = manager.getPackageUid(packageName, 0)
            fun pids() = service.runningTargets.filter { it.uid == uid && it.processName.substringBefore(':') == packageName }
                .mapTo(mutableSetOf()) { it.pid }
            val before = pids()
            assertTrue(before.isNotEmpty())
            val realStore = GlobalContext.get().get<ModuleStore.Hooker>()
            val settings = realStore.configuration.value
            assertEquals(settings, fixture.store.configuration.value)
            try {
                block(fixture, service, packageName)
                assertEquals(before, pids())
                assertEquals(settings, realStore.configuration.value)
            } finally {
                if (FrameworkClient.profileSyncState.value?.phase != ProfileSyncPhase.READY) {
                    FrameworkClient.onFrameworkConnected(realStore, manager, service)
                }
            }
        }
    }

    private suspend fun withFixture(packageName: String, block: suspend (RecoveryFixture) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = RecoveryFixture(context, packageName)
        val realLog = GlobalContext.get().get<FrameworkActivityLog>()
        FrameworkClient.setActivityLog(fixture.log)
        try {
            block(fixture)
        } finally {
            FrameworkClient.setActivityLog(realLog)
            fixture.clear()
        }
    }
}

private class RecoveryFixture(val context: Context, packageName: String) {
    private val name = "framework-recovery-test-${UUID.randomUUID()}"
    private val profilePrefs = context.getSharedPreferences(SharedPreferenceModuleStore.NAME, Context.MODE_PRIVATE)
    private val fixturePrefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    var failProfileReads = 0
    var failJournalCommit = false

    private val managed = object : ContextWrapper(context) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            if (name == SharedPreferenceModuleStore.NAME) object : SharedPreferences by profilePrefs {
                override fun getAll(): MutableMap<String, *> {
                    if (failProfileReads > 0) {
                        failProfileReads--
                        throw IOException("Test profile read failure")
                    }
                    return profilePrefs.all
                }
            } else object : SharedPreferences by fixturePrefs {
                override fun edit(): SharedPreferences.Editor {
                    val editor = fixturePrefs.edit()
                    return object : SharedPreferences.Editor by editor {
                        override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { editor.putLong(key, value) }
                        override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                            editor.putStringSet(key, values)
                        }
                        override fun commit() = !failJournalCommit && editor.commit()
                    }
                }
            }
    }

    init {
        val realFramework = context.getSharedPreferences(SharedPreferenceModuleStore.FRAMEWORK_STATE, Context.MODE_PRIVATE)
        check(fixturePrefs.edit().putLong("app_reload_generation", 12)
            .putStringSet("app_reload_packages", setOf(packageName))
            .putString("virtual_camera", realFramework.getString("virtual_camera", null)).commit())
    }

    val store = SharedPreferenceModuleStore.Hooker(managed)
    val log = FrameworkActivityLog { fixturePrefs }
    private val scopes = PendingScopeRequests(fixturePrefs, { store.configuration.value },
        isInstalled = { false }, resolveDeviceScopes = { emptySet() }, approvedScopes = { emptySet() }, submit = { _, _ -> false })
    val reader = FrameworkDiagnosticsReader(managed, store, scopes, log)

    fun clear() {
        check(fixturePrefs.edit().clear().commit())
        context.deleteSharedPreferences(name)
    }
}
