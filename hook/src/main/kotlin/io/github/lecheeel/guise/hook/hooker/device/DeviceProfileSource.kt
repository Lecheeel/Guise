package io.github.lecheeel.guise.hook.hooker.device

import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.hook.util.HookRuntime
import kotlinx.serialization.json.Json
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Keep preference and disk access off Android service Binder and provider threads. */
internal class DeviceProfileSource(
    private val runtime: HookRuntime,
    private val openPreferences: () -> SharedPreferences,
) {
    @Volatile
    var profile: HookProfiles = HookProfiles.Empty
        private set

    fun start(reconcile: (HookProfiles) -> Unit = {}) {
        var preferences: SharedPreferences? = null
        var previous: String? = null
        var lastFailure: String? = null
        val worker = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "GuiseDeviceProfile").apply { isDaemon = true }
        }
        worker.scheduleWithFixedDelay({
            try {
                val remote = preferences ?: openPreferences().also {
                    preferences = it
                    runtime.debug("Connected to device preferences in ${runtime.packageName}")
                }
                val json = SharedPreferenceModuleStore.configurationJson(remote)
                if (json != previous) {
                    profile = json?.let { Json.decodeFromString<ModuleConfiguration>(it).device.active }
                        ?: HookProfiles.Empty
                    previous = json
                    runtime.debug("Device profile refreshed in ${runtime.packageName}. Active: ${profile.isAvailable}")
                }
                reconcile(profile)
                lastFailure = null
            } catch (error: Exception) {
                profile = HookProfiles.Empty
                preferences = null
                previous = null
                runCatching { reconcile(HookProfiles.Empty) }.onFailure {
                    if (lastFailure == null) runtime.warn("Cannot restore device profile", it)
                }
                val failure = error.javaClass.name
                if (failure != lastFailure) runtime.warn("Device profile unavailable", error)
                lastFailure = failure
            }
        }, 0, 1, TimeUnit.SECONDS)
    }
}
