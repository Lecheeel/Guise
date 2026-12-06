package io.github.lecheeel.guise.client

import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.PendingAppReloads
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File

/** Public framework API; scope approval belongs to the framework's own UI. */
object FrameworkClient {
    private val messages = Channel<Int>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()
    private val unapprovedScopeRequests = Channel<UnapprovedScopeRequest>(Channel.UNLIMITED)
    internal val unapprovedScopes = unapprovedScopeRequests.receiveAsFlow()
    private val scopes = FrameworkScopes { ModuleStatus.service }
    val approvedPackages = scopes.approvedPackages
    internal val requestedPackages = scopes.requestedPackages
    private val profileSync = MutableStateFlow<ProfileSyncProgress?>(null)
    internal val profileSyncState = profileSync.asStateFlow()
    val synchronizedServiceState = profileSync
        .map { it?.takeIf { progress -> progress.phase == ProfileSyncPhase.READY }?.service }
        .distinctUntilChanged()
    private val profileMutation = Mutex()
    private lateinit var activityLog: FrameworkActivityLog

    internal fun setActivityLog(log: FrameworkActivityLog) {
        activityLog = log
    }

    internal fun readDiagnostics(service: XposedService, previous: FrameworkDiagnostics? = null) = FrameworkDiagnostics(
        name = previous?.name ?: service.frameworkName,
        version = previous?.version ?: service.frameworkVersion,
        apiVersion = previous?.apiVersion ?: service.apiVersion,
        approvedPackages = (readScope(service) ?: service.scope.toSet()).sorted(),
        runningTargets = service.runningTargets.map(HookedTarget::toFrameworkProcess)
            .sortedWith(compareBy<FrameworkProcess> { it.processName }.thenBy { it.pid }),
    )

    internal suspend fun saveProfile(
        store: ModuleStore.Hooker,
        profiles: HookProfiles,
        packageManager: PackageManager,
        scopeRequests: PendingScopeRequests,
    ): ProfileApplyStatus = profileMutation.withLock {
        val packageName = requireNotNull(profiles.packageName)
        val before = store.configuration.value
        store.set(profiles)
        val after = store.configuration.value
        val service = ModuleStatus.service
        if (service == null && before != after) activityLog.record(FrameworkEventKind.PROFILES_SAVED_LOCALLY)
        val pending = service?.let { synchronize(store, it) }
        scopeRequests.onAppProfileSaved(packageName)
        if (service == null || pending == null) return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        val result = applyRunningProfiles(store, service, packageManager, pending)
        if (ModuleStatus.service === service &&
            !after.matches(packageName) &&
            before.effectiveProfile(packageName).isAvailable &&
            (result == ProfileApplyStatus.SAVED || result == ProfileApplyStatus.HOT_RELOADED) &&
            after.cameraFor(packageName) == null && store.cameraPreviewTarget != packageName
        ) {
            // A process already in memory needs to retire its hooks before scope is removed.
            runCatching { service.removeScope(listOf(packageName)) }
                .onFailure(::onScopeError)
            refreshScope()
        }
        result
    }

    internal suspend fun saveAppSettings(
        store: ModuleStore.Hooker,
        packageManager: PackageManager,
        scopeRequests: PendingScopeRequests? = null,
        editedPackages: Set<String> = emptySet(),
        write: () -> Unit,
    ): ProfileApplyStatus = profileMutation.withLock {
        val before = store.configuration.value
        write()
        val after = store.configuration.value
        val service = ModuleStatus.service
        if (service == null && before != after) activityLog.record(FrameworkEventKind.PROFILES_SAVED_LOCALLY)
        val pending = service?.let { synchronize(store, it) }
        scopeRequests?.onAppSettingsSaved(newlyEffectiveAllowlistedApps(before, after), editedPackages)
        if (service == null || pending == null) return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        applyRunningProfiles(store, service, packageManager, pending)
    }

    internal suspend fun syncCameraSelection(store: ModuleStore.Hooker, packageManager: PackageManager) =
        profileMutation.withLock {
            val service = ModuleStatus.service ?: return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
            val pending = synchronize(store, service) ?: return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
            applyRunningProfiles(store, service, packageManager, pending)
        }

    internal suspend fun setVirtualCamera(
        store: ModuleStore.Hooker,
        packageManager: PackageManager,
        session: VirtualCameraSession?,
        media: File? = null,
    ): ProfileApplyStatus = profileMutation.withLock {
        val service = ModuleStatus.service
        val before = store.configuration.value.virtualCamera
        if (session != null) {
            check(before == null) { "The virtual camera is already running" }
            check(service != null && session.packageName in service.scope) { "Approve the camera target in the framework first" }
            val remoteFile = session.remoteFile
            if (remoteFile != null) {
                checkNotNull(media)
                try {
                    media.inputStream().use { input ->
                        ParcelFileDescriptor.AutoCloseOutputStream(service.openRemoteFile(remoteFile)).use { output ->
                            output.channel.truncate(0)
                            input.copyTo(output)
                            output.fd.sync()
                        }
                    }
                } catch (error: Exception) {
                    runCatching { service.deleteRemoteFile(remoteFile) }.onFailure {
                        Log.w("GuiseService", "Could not delete an incomplete camera media file", it)
                    }
                    throw error
                }
            }
        }
        store.setVirtualCamera(session)
        val pending = service?.let { synchronize(store, it) }
        if (service == null || pending == null) return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        applyRunningProfiles(store, service, packageManager, pending)
    }

    internal suspend fun onFrameworkConnected(
        store: ModuleStore.Hooker,
        packageManager: PackageManager,
        service: XposedService,
    ) {
        var result = profileMutation.withLock {
            if (ModuleStatus.service !== service) return
            refreshScope()
            publishAndApply(store, packageManager, service)
        }
        if (result == ProfileApplyStatus.WAITING_FOR_FRAMEWORK && hasSyncFailed(service)) {
            delay(750L)
            result = profileMutation.withLock {
                if (!hasSyncFailed(service)) return@withLock ProfileApplyStatus.SAVED
                publishAndApply(store, packageManager, service)
            }
        }
        if (result != ProfileApplyStatus.SAVED && result != ProfileApplyStatus.WAITING_FOR_FRAMEWORK) {
            messages.trySend(result.message)
        }
    }

    internal suspend fun retryPendingProfiles(
        store: ModuleStore.Hooker,
        packageManager: PackageManager,
        service: XposedService?,
    ): ProfileApplyStatus = profileMutation.withLock {
        if (service == null || ModuleStatus.service !== service) return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        if (isSynchronized(service)) {
            applyRunningProfiles(store, service, packageManager, store.pendingAppReloads())
        } else {
            publishAndApply(store, packageManager, service)
        }
    }

    private suspend fun publishAndApply(
        store: ModuleStore.Hooker,
        packageManager: PackageManager,
        service: XposedService,
    ): ProfileApplyStatus {
        val pending = synchronize(store, service) ?: return ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        return applyRunningProfiles(store, service, packageManager, pending)
    }

    internal fun onFrameworkDisconnected(service: XposedService) {
        scopes.disconnect(service)
        profileSync.update { state -> state?.takeUnless { it.service === service } }
    }

    private fun synchronize(store: ModuleStore.Hooker, service: XposedService): PendingAppReloads? {
        if (!updateProfileSync(service, ProfileSyncPhase.SYNCING)) return null
        val pending = runCatching { store.synchronize(service) }.getOrElse {
            updateProfileSync(service, ProfileSyncPhase.FAILED)
            activityLog.record(FrameworkEventKind.PROFILE_SYNC_FAILED)
            Log.w("GuiseService", "Could not synchronize profiles", it)
            return null
        }
        if (!updateProfileSync(service, ProfileSyncPhase.READY)) return null
        activityLog.record(FrameworkEventKind.PROFILES_SYNCED)
        return pending
    }

    private fun updateProfileSync(service: XposedService, phase: ProfileSyncPhase): Boolean {
        if (ModuleStatus.service !== service) return false
        profileSync.value = ProfileSyncProgress(service, phase)
        if (ModuleStatus.service === service) return true
        onFrameworkDisconnected(service)
        return false
    }

    internal suspend fun retryAppReload(
        store: ModuleStore.Hooker,
        packageManager: PackageManager,
        packageName: String,
    ): ProfileApplyStatus = profileMutation.withLock {
        require(AppScope.supports(packageName))
        val pending = store.pendingAppReloads()
        if (packageName !in pending.packages) return@withLock ProfileApplyStatus.SAVED
        val service = ModuleStatus.service?.takeIf(::isSynchronized)
            ?: return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        applyRunningProfiles(store, service, packageManager, pending.copy(packages = setOf(packageName)))
    }

    private suspend fun applyRunningProfiles(
        store: ModuleStore.Hooker,
        service: XposedService,
        packageManager: PackageManager,
        pending: PendingAppReloads,
    ): ProfileApplyStatus {
        if (pending.packages.isEmpty()) return ProfileApplyStatus.SAVED
        val targets = runCatching {
            val eligible = pending.packages.intersect(service.scope.toSet())
            if (eligible.isEmpty()) return@runCatching emptyList()
            val uids = mutableMapOf<String, Int>()
            service.runningTargets.filter { target ->
                shouldReloadApp(target.processName, target.uid, eligible) { name ->
                    uids.getOrPut(name) { runCatching { packageManager.getPackageUid(name, 0) }.getOrDefault(-1) }
                }
            }
        }.getOrElse {
            Log.w("GuiseService", "Could not list running Guise profiles", it)
            activityLog.recordReloadFailure(ReloadFailureStage.LIST_PROCESSES, pending.packages.size)
            return ProfileApplyStatus.REOPEN_APPS
        }
        val results = coroutineScope {
            targets.map { target -> async { requestFrameworkReload(service, target, timeoutMillis = 7_000) } }.awaitAll()
        }
        if (ModuleStatus.service !== service) return ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        val failed = results.filter { it.outcome.needsRetry }
            .mapTo(mutableSetOf()) { it.target.processName.substringBefore(':') }
        val reloaded = results.any { it.outcome == FrameworkReloadOutcome.SUCCEEDED }
        val completed = pending.packages - failed
        val journalUpdated = completed.isEmpty() ||
            runCatching { store.completeAppReloads(pending.generation, completed) }
                .onFailure { Log.w("GuiseService", "Could not clear completed profile reloads", it) }
                .isSuccess
        val remaining = if (journalUpdated) failed.size else pending.packages.size
        activityLog.recordReloads(results.map(FrameworkTargetReload::detail), appsAwaitingRetry = remaining)
        if (!journalUpdated) activityLog.recordReloadFailure(ReloadFailureStage.UPDATE_PENDING_WORK, remaining)
        return when {
            failed.isNotEmpty() -> ProfileApplyStatus.REOPEN_APPS
            !journalUpdated -> ProfileApplyStatus.RELOAD_CONFIRMATION_FAILED
            reloaded -> ProfileApplyStatus.HOT_RELOADED
            else -> ProfileApplyStatus.SAVED
        }
    }

    internal suspend fun reloadForDiagnostics(
        service: XposedService,
        target: HookedTarget,
        inspectInstallation: Boolean = false,
    ): FrameworkTargetReload {
        val result = requestFrameworkReload(service, target, timeoutMillis = 20_000, inspectInstallation = inspectInstallation)
        activityLog.recordReloads(listOf(result.detail()), appsAwaitingRetry = 0)
        return result
    }

    internal suspend fun inspectCameraOutputs(packageName: String, packageManager: PackageManager): List<FrameworkReloadDetail> =
        profileMutation.withLock {
            val service = ModuleStatus.service ?: return@withLock emptyList()
            if (packageName !in service.scope) return@withLock emptyList()
            val uid = packageManager.getPackageUid(packageName, 0)
            val targets = service.runningTargets.filter {
                shouldReloadApp(it.processName, it.uid, setOf(packageName)) { uid }
            }
            coroutineScope {
                targets.map { target ->
                    async { requestFrameworkReload(service, target, timeoutMillis = 7_000, inspectInstallation = true).detail() }
                }.awaitAll()
            }
        }

    fun refreshScope() {
        val service = ModuleStatus.service ?: return
        runCatching { readScope(service) }
            .onFailure { Log.e("GuiseService", "Could not read module scope", it) }
    }

    private fun readScope(service: XposedService): Set<String>? {
        val revision = scopes.beginRead(service) ?: return null
        val approved = service.scope.toSet()
        scopes.updateApproved(service, revision, approved)
        return approved
    }

    fun requestScope(packages: Set<String>) {
        requestFrameworkScope(packages.filter(AppScope::supports).toSet())
    }

    internal fun requestDeviceScopes(packages: Set<String>) {
        requestFrameworkScope(packages.intersect(DeviceServiceScope.packages))
    }

    internal fun submitPendingScopes(applications: Set<String>, devicePackages: Set<String>): Boolean {
        val service = ModuleStatus.service ?: return false
        return ModuleStatus.service === service && isSynchronized(service) &&
            requestFrameworkScope(applications + devicePackages, service, reportUnavailable = false)
    }

    private fun isSynchronized(service: XposedService): Boolean =
        profileSync.value.let { it != null && it.service === service && it.phase == ProfileSyncPhase.READY }

    private fun hasSyncFailed(service: XposedService): Boolean = ModuleStatus.service === service &&
        profileSync.value.let { it?.service === service && it.phase == ProfileSyncPhase.FAILED }

    private fun requestFrameworkScope(
        packages: Set<String>,
        service: XposedService? = ModuleStatus.service,
        reportUnavailable: Boolean = true,
    ): Boolean {
        if (packages.isEmpty()) return true
        if (service == null) {
            if (reportUnavailable) messages.trySend(R.string.framework_unavailable)
            return false
        }
        return runCatching {
            val approved = readScope(service) ?: return false
            if (ModuleStatus.service !== service) return false
            val batch = scopes.reserve(service, packages - approved) ?: return ModuleStatus.service === service
            submitScopeBatch(batch)
        }.onFailure(::onScopeError).isSuccess
    }

    private fun submitScopeBatch(batch: ScopeBatch<XposedService>) {
        val packages = batch.packages
        val successMessage = when (packages.count { it in DeviceServiceScope.packages }) {
            0 -> R.string.scope_approved
            packages.size -> R.string.device_profile_scope_approved
            else -> R.string.scope_app_and_device_approved
        }
        activityLog.record(FrameworkEventKind.SCOPE_REQUESTED, count = packages.size)
        try {
            batch.service.requestScope(packages.toList(), object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: List<String>) {
                    val accepted = scopes.finish(batch, approved.toSet()) ?: return
                    activityLog.record(FrameworkEventKind.SCOPE_RESULT, count = accepted.size, remaining = packages.size - accepted.size)
                    reportUnapproved(batch, accepted)
                    messages.trySend(if (accepted.size == packages.size) successMessage else R.string.scope_failed)
                }

                override fun onScopeRequestFailed(message: String) {
                    val accepted = scopes.finish(batch) ?: return
                    Log.w("GuiseService", "Scope request failed: $message")
                    activityLog.record(FrameworkEventKind.SCOPE_FAILED, remaining = packages.size - accepted.size)
                    reportUnapproved(batch, accepted)
                    messages.trySend(R.string.scope_failed)
                }
            })
        } catch (error: Exception) {
            scopes.finish(batch)
            throw error
        }
    }

    private fun reportUnapproved(batch: ScopeBatch<XposedService>, accepted: Set<String>) {
        val unapproved = batch.packages - accepted
        if (unapproved.isNotEmpty()) unapprovedScopeRequests.trySend(UnapprovedScopeRequest(batch.service, unapproved))
    }

    private fun onScopeError(error: Throwable) {
        Log.e("GuiseService", "Could not update module scope", error)
        activityLog.record(FrameworkEventKind.SCOPE_FAILED)
        messages.trySend(R.string.scope_failed)
    }
}

internal data class UnapprovedScopeRequest(val service: XposedService, val packages: Set<String>)

@Serializable
internal enum class ProfileSyncPhase { DISCONNECTED, SYNCING, READY, FAILED }

internal data class ProfileSyncProgress(val service: XposedService, val phase: ProfileSyncPhase)

internal data class FrameworkDiagnostics(
    val name: String,
    val version: String,
    val apiVersion: Int,
    val approvedPackages: List<String>,
    val runningTargets: List<FrameworkProcess>,
)

internal data class FrameworkProcess(
    val pid: Int,
    val uid: Int,
    val processName: String,
    val versionCode: Long,
    val state: HookedTarget.State,
)

internal fun HookedTarget.toFrameworkProcess() = FrameworkProcess(pid, uid, processName, loadedVersionCode, state)

internal enum class ProfileApplyStatus(val message: Int) {
    SAVED(R.string.settings_saved),
    WAITING_FOR_FRAMEWORK(R.string.profile_waiting_for_framework),
    HOT_RELOADED(R.string.profile_hot_reloaded),
    REOPEN_APPS(R.string.profile_saved_reopen_apps),
    RELOAD_CONFIRMATION_FAILED(R.string.framework_event_reload_journal_failed),
}
