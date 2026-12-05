package io.github.lecheeel.guise.client

import android.content.Context
import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

internal data class FrameworkInspection(val diagnostics: FrameworkDiagnostics?, val refreshFailed: Boolean = false)

internal class FrameworkDiagnosticsReader(
    context: Context,
    private val store: ModuleStore.Hooker,
    private val scopes: PendingScopeRequests,
    private val activityLog: FrameworkActivityLog,
) {
    private val preferences = context.getSharedPreferences(SharedPreferenceModuleStore.FRAMEWORK_STATE, Context.MODE_PRIVATE)
    private val packageManager = context.packageManager

    private fun pendingPreferenceChanges(): Flow<Unit> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != FrameworkActivityLog.KEY) trySend(Unit)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    private fun observePending(): Flow<FrameworkWork> = combine(
        pendingPreferenceChanges(), store.configuration, FrameworkClient.approvedPackages, FrameworkClient.requestedPackages,
    ) { _, _, _, _ -> pendingWork() }
        .distinctUntilChanged().flowOn(Dispatchers.IO)

    val activity: Flow<List<FrameworkEvent>> = activityLog.events
    val work: Flow<FrameworkWork> = combine(observePending(), ModuleStatus.serviceState, FrameworkClient.profileSyncState) { queued, service, sync ->
        queued.copy(sync = phase(service, sync))
    }

    fun observeFramework(
        service: XposedService,
        refreshes: Flow<Unit>,
        previous: FrameworkDiagnostics? = null,
    ): Flow<FrameworkInspection> = flow {
        var latest = previous
        val changes = activity.map { events -> events.firstOrNull { it.kind.updatesFrameworkDiagnostics } }
            .distinctUntilChanged().drop(1).map { Unit }
        merge(diagnosticsTicks(), refreshes, changes).conflate().collect {
            val inspection = try {
                val diagnostics = FrameworkClient.readDiagnostics(service, latest)
                latest = diagnostics
                FrameworkInspection(diagnostics)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                FrameworkInspection(latest, refreshFailed = true)
            }
            emit(inspection)
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    suspend fun snapshot(): FrameworkWork = pendingWork().copy(
        sync = phase(ModuleStatus.service, FrameworkClient.profileSyncState.value),
    )

    suspend fun retryPendingProfiles(service: XposedService): ProfileApplyStatus = withContext(Dispatchers.IO) {
        val outcome = FrameworkClient.retryPendingProfiles(store, packageManager, service)
        if (outcome != ProfileApplyStatus.WAITING_FOR_FRAMEWORK) scopes.onFrameworkAvailable()
        outcome
    }

    suspend fun retryPendingScopes(service: XposedService): Boolean = withContext(Dispatchers.IO) {
        ModuleStatus.service === service && scopes.retryRequests()
    }

    fun activitySnapshot(): List<FrameworkEvent> = activityLog.snapshot()

    private suspend fun pendingWork(): FrameworkWork {
        val scope = scopes.snapshot()
        return FrameworkWork(
            scopePackages = scope.applications,
            submittedScopePackages = scope.submittedApplications,
            deviceScope = scope.device,
            reloadPackages = store.pendingAppReloads().packages.sorted(),
            deviceScopePackages = scope.devicePackages,
            submittedDeviceScopePackages = scope.submittedDevicePackages,
            deferredDeviceScopePackages = scope.deferredDevicePackages,
            unapprovedScopePackages = scope.unapproved,
            scopeRequestsInFlight = FrameworkClient.requestedPackages.value
                .intersect(scope.applications + scope.devicePackages).sorted(),
        )
    }

    private fun phase(service: XposedService?, sync: ProfileSyncProgress?): ProfileSyncPhase = when {
        service == null -> ProfileSyncPhase.DISCONNECTED
        sync?.service === service -> sync.phase
        else -> ProfileSyncPhase.SYNCING
    }
}

private const val DIAGNOSTICS_REFRESH_INTERVAL_MILLIS = 3_000L

private fun diagnosticsTicks() = flow {
    while (true) {
        emit(Unit)
        delay(DIAGNOSTICS_REFRESH_INTERVAL_MILLIS)
    }
}

private val FrameworkEventKind.updatesFrameworkDiagnostics: Boolean get() = when (this) {
    FrameworkEventKind.RELOAD_RESULT, FrameworkEventKind.RELOAD_FAILED,
    FrameworkEventKind.SCOPE_RESULT, FrameworkEventKind.SCOPE_FAILED -> true
    else -> false
}
