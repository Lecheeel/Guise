package io.github.lecheeel.guise.client

import android.content.Context
import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

internal class FrameworkDiagnosticsReader(
    context: Context,
    private val store: ModuleStore.Hooker,
    private val scopes: PendingScopeRequests,
    private val activityLog: FrameworkActivityLog,
) {
    private val preferences = context.getSharedPreferences(SharedPreferenceModuleStore.FRAMEWORK_STATE, Context.MODE_PRIVATE)

    private fun observePending(): Flow<FrameworkWork> = callbackFlow<Unit> {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != FrameworkActivityLog.KEY) trySend(Unit)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().combine(store.configuration) { _, _ -> pendingWork() }
        .distinctUntilChanged().flowOn(Dispatchers.IO)

    val activity: Flow<List<FrameworkEvent>> = activityLog.events
    val work: Flow<FrameworkWork> = combine(observePending(), ModuleStatus.serviceState, FrameworkClient.profileSyncState) { queued, service, sync ->
        queued.copy(sync = phase(service, sync))
    }

    suspend fun snapshot(): FrameworkWork = pendingWork().copy(
        sync = phase(ModuleStatus.service, FrameworkClient.profileSyncState.value),
    )

    fun activitySnapshot(): List<FrameworkEvent> = activityLog.snapshot()

    private suspend fun pendingWork(): FrameworkWork {
        val scope = scopes.snapshot()
        return FrameworkWork(
            scopePackages = scope.applications,
            deviceScope = scope.device,
            reloadPackages = store.pendingAppReloads().packages.sorted(),
        )
    }

    private fun phase(service: XposedService?, sync: ProfileSyncProgress?): ProfileSyncPhase = when {
        service == null -> ProfileSyncPhase.DISCONNECTED
        sync?.service === service -> sync.phase
        else -> ProfileSyncPhase.SYNCING
    }
}
