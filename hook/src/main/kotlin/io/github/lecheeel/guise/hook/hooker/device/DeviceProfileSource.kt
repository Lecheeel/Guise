package io.github.lecheeel.guise.hook.hooker.device

import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.hook.util.HookRuntime
import kotlinx.serialization.json.Json
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/** Keep preference and disk access off Android service Binder and provider threads. */
internal class DeviceProfileSource(
    private val runtime: HookRuntime,
    initialConfiguration: String? = null,
    private val openPreferences: () -> SharedPreferences,
) {
    private val refreshLock = ReentrantLock()
    private var worker: ScheduledExecutorService? = null
    private var reconcile: (HookProfiles) -> Unit = {}

    @Volatile
    var configurationJson: String? = initialConfiguration
        private set

    @Volatile
    var profile: HookProfiles = decode(initialConfiguration)
        private set

    fun start(reconcile: (HookProfiles) -> Unit = {}) {
        check(worker == null)
        this.reconcile = reconcile
        var preferences: SharedPreferences? = null
        var lastFailure: String? = null
        val worker = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "GuiseDeviceProfile").apply { isDaemon = true }
        }
        this.worker = worker
        worker.scheduleWithFixedDelay({
            if (!refreshLock.tryLock()) return@scheduleWithFixedDelay
            try {
                val remote = preferences ?: openPreferences().also {
                    preferences = it
                    runtime.debug("Connected to device preferences in ${runtime.packageName}")
                }
                val json = SharedPreferenceModuleStore.configurationJson(remote)
                if (json != configurationJson) {
                    profile = decode(json)
                    configurationJson = json
                    runtime.debug("Device profile refreshed in ${runtime.packageName}. Active: ${profile.isAvailable}")
                }
                reconcile(profile)
                lastFailure = null
            } catch (error: Exception) {
                profile = HookProfiles.Empty
                preferences = null
                configurationJson = null
                runCatching { reconcile(HookProfiles.Empty) }.onFailure {
                    if (lastFailure == null) runtime.warn("Cannot restore device profile", it)
                }
                val failure = error.javaClass.name
                if (failure != lastFailure) runtime.warn("Device profile unavailable", error)
                lastFailure = failure
            } finally {
                refreshLock.unlock()
            }
        }, 0, 1, TimeUnit.SECONDS)
    }

    fun stopForReload(): Boolean {
        val current = worker ?: return true
        if (!refreshLock.tryLock(2, TimeUnit.SECONDS)) return false
        try {
            current.shutdown()
            worker = null
        } finally {
            refreshLock.unlock()
        }
        try {
            if (current.awaitTermination(2, TimeUnit.SECONDS)) return true
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        start(reconcile)
        return false
    }

    private fun decode(value: String?): HookProfiles =
        value?.let { Json.decodeFromString<ModuleConfiguration>(it).device.active } ?: HookProfiles.Empty
}
