package io.github.lecheeel.guise.client

import android.content.pm.PackageManager
import android.util.Log
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.HotReloadResult
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Public framework API; scope approval belongs to the framework's own UI. */
object FrameworkClient {
    private val messages = Channel<Int>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()
    private val scope = MutableStateFlow<Set<String>?>(null)
    val approvedPackages = scope.asStateFlow()
    private val profileMutation = Mutex()

    internal fun readDiagnostics(service: XposedService) = FrameworkDiagnostics(
        name = service.frameworkName,
        version = service.frameworkVersion,
        apiVersion = service.apiVersion,
        approvedPackages = service.scope.sorted(),
        runningTargets = service.runningTargets.sortedWith(compareBy<HookedTarget> { it.processName }.thenBy { it.pid }),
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
        scopeRequests.onAppProfileSaved(packageName)
        val service = ModuleStatus.service ?: return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        val result = applyRunningProfiles(service, packageManager, before, after)
        if (!after.effectiveProfile(packageName).isAvailable && before.effectiveProfile(packageName).isAvailable) {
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
        write: () -> Unit,
    ): ProfileApplyStatus = profileMutation.withLock {
        val before = store.configuration.value
        write()
        val after = store.configuration.value
        scopeRequests?.onAllowlistSaved(newlyEffectiveAllowlistedApps(before, after))
        val service = ModuleStatus.service ?: return@withLock ProfileApplyStatus.WAITING_FOR_FRAMEWORK
        applyRunningProfiles(service, packageManager, before, after)
    }

    private suspend fun applyRunningProfiles(
        service: XposedService,
        packageManager: PackageManager,
        before: ModuleConfiguration,
        after: ModuleConfiguration,
    ): ProfileApplyStatus {
        if (before == after) return ProfileApplyStatus.SAVED
        val targets = runCatching {
            val approved = service.scope.toSet()
            val uids = mutableMapOf<String, Int>()
            service.runningTargets.filter { target ->
                shouldReloadApp(target.processName, target.uid, approved, before, after) { name ->
                    uids.getOrPut(name) { runCatching { packageManager.getPackageUid(name, 0) }.getOrDefault(-1) }
                }
            }
        }.getOrElse {
            Log.w("GuiseService", "Could not list running Guise profiles", it)
            return ProfileApplyStatus.REOPEN_APPS
        }
        if (targets.isEmpty()) return ProfileApplyStatus.SAVED
        val results = coroutineScope {
            targets.map { target -> async { reloadTarget(service, target) } }.awaitAll()
        }
        return when {
            results.any { it != HotReloadResult.Status.SUCCEEDED && it != HotReloadResult.Status.PROCESS_DIED } ->
                ProfileApplyStatus.REOPEN_APPS
            results.any { it == HotReloadResult.Status.SUCCEEDED } -> ProfileApplyStatus.HOT_RELOADED
            else -> ProfileApplyStatus.SAVED
        }
    }

    private suspend fun reloadTarget(service: XposedService, target: HookedTarget): HotReloadResult.Status? {
        val reply = CompletableDeferred<HotReloadResult.Status>()
        runCatching {
            service.hotReloadModule(target, null) { _, result -> reply.complete(result.status()) }
        }.onFailure {
            Log.w("GuiseService", "Could not request profile reload for ${target.processName}", it)
            return null
        }
        return withTimeoutOrNull(7_000) { reply.await() }
    }

    fun refreshScope() {
        val service = ModuleStatus.service
        scope.value = runCatching { service?.scope?.toSet() }
            .onFailure { Log.e("GuiseService", "Could not read module scope", it) }
            .getOrNull()
    }

    fun requestScope(packages: Set<String>) {
        requestFrameworkScope(packages.filter(AppScope::supports).toSet())
    }

    internal fun requestDeviceScopes(packages: Set<String>) {
        requestFrameworkScope(packages.intersect(DeviceServiceScope.packages))
    }

    internal fun submitPendingScopes(packageManager: PackageManager, applications: Set<String>, device: Boolean): Boolean {
        if (ModuleStatus.service == null) return false
        return runCatching {
            val devicePackages = if (device) packageManager.deviceScopePackages() else emptySet()
            requestFrameworkScope(applications + devicePackages, reportUnavailable = false)
        }.onFailure(::onScopeError).getOrDefault(false)
    }

    private fun requestFrameworkScope(
        packages: Set<String>,
        reportUnavailable: Boolean = true,
    ): Boolean {
        if (packages.isEmpty()) return true
        val service = ModuleStatus.service
        if (service == null) {
            if (reportUnavailable) messages.trySend(R.string.framework_unavailable)
            return false
        }
        return runCatching {
            val approved = service.scope.toSet()
            scope.value = approved
            val missing = (packages - approved).toList()
            if (missing.isNotEmpty()) {
                val deviceCount = missing.count { it in DeviceServiceScope.packages }
                val successMessage = when (deviceCount) {
                    0 -> R.string.scope_approved
                    missing.size -> R.string.device_profile_scope_approved
                    else -> R.string.scope_app_and_device_approved
                }
                service.requestScope(missing, object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(approved: List<String>) {
                        if (ModuleStatus.service === service) scope.value = scope.value.orEmpty() + approved
                        messages.trySend(if (approved.containsAll(missing)) successMessage else R.string.scope_failed)
                    }

                    override fun onScopeRequestFailed(message: String) {
                        Log.w("GuiseService", "Scope request failed: $message")
                        messages.trySend(R.string.scope_failed)
                    }
                })
            }
        }.onFailure(::onScopeError).isSuccess
    }

    private fun onScopeError(error: Throwable) {
        Log.e("GuiseService", "Could not update module scope", error)
        messages.trySend(R.string.scope_failed)
    }
}

internal data class FrameworkDiagnostics(
    val name: String,
    val version: String,
    val apiVersion: Int,
    val approvedPackages: List<String>,
    val runningTargets: List<HookedTarget>,
)

internal enum class ProfileApplyStatus(val message: Int) {
    SAVED(R.string.settings_saved),
    WAITING_FOR_FRAMEWORK(R.string.profile_waiting_for_framework),
    HOT_RELOADED(R.string.profile_hot_reloaded),
    REOPEN_APPS(R.string.profile_saved_reopen_apps),
}
