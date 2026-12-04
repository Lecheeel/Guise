package io.github.lecheeel.guise.client

import android.util.Log
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/** Public framework API; scope approval belongs to the framework's own UI. */
object FrameworkClient {
    private val messages = Channel<Int>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()
    private val scope = MutableStateFlow<Set<String>?>(null)
    val approvedPackages = scope.asStateFlow()

    @Synchronized
    fun saveProfile(store: ModuleStore.Hooker, profiles: HookProfiles) {
        val packageName = requireNotNull(profiles.packageName)
        val previouslyEnabled = store.isEnabled(packageName)
        store.set(profiles)
        if (store.isEnabled(packageName)) {
            requestScope(setOf(packageName))
        } else if (previouslyEnabled) {
            val service = ModuleStatus.service ?: return
            runCatching { service.removeScope(listOf(packageName)) }
                .onFailure(::onScopeError)
            refreshScope()
        }
    }

    fun refreshScope() {
        val service = ModuleStatus.service
        scope.value = runCatching { service?.scope?.toSet() }
            .onFailure { Log.e("GuiseService", "Could not read module scope", it) }
            .getOrNull()
    }

    fun requestScope(packages: Set<String>) = requestFrameworkScope(packages.filter(AppScope::supports).toSet())

    fun requestDeviceScopes(packages: Set<String>) = requestFrameworkScope(
        packages.intersect(DeviceServiceScope.packages),
        R.string.device_profile_scope_approved,
    )

    private fun requestFrameworkScope(packages: Set<String>, successMessage: Int = R.string.scope_approved) {
        if (packages.isEmpty()) return
        val service = ModuleStatus.service
        if (service == null) {
            messages.trySend(R.string.framework_unavailable)
            return
        }
        runCatching {
            val approved = service.scope.toSet()
            scope.value = approved
            val missing = (packages - approved).toList()
            if (missing.isNotEmpty()) {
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
        }.onFailure(::onScopeError)
    }

    private fun onScopeError(error: Throwable) {
        Log.e("GuiseService", "Could not update module scope", error)
        messages.trySend(R.string.scope_failed)
    }
}
