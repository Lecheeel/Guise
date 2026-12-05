package io.github.lecheeel.guise.hook.hooker.device

import android.content.SharedPreferences
import android.location.GnssMeasurementsEvent
import android.location.GnssStatus
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.DeviceRuntimeConfiguration
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.ReplaySatellite
import io.github.lecheeel.guise.hook.profile.runtimeConfigurationJson
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Keep preference and disk access off Android service Binder and provider threads. */
internal class DeviceProfileSource(
    private val runtime: HookRuntime,
    initialConfiguration: String? = null,
    private val openPreferences: () -> SharedPreferences,
) {
    data class DeviceConfiguration(
        val profile: HookProfiles,
        val replay: EnvironmentReplay?,
        val satelliteStatus: GnssStatus? = null,
        val gnssMeasurements: GnssMeasurementsEvent? = null,
    )

    private val refreshLock = ReentrantLock()

    @Volatile
    private var worker: Worker? = null

    @Volatile
    var configurationJson: String? = initialConfiguration
        private set

    @Volatile
    var configuration: DeviceConfiguration = decode(initialConfiguration)
        private set

    val profile: HookProfiles get() = configuration.profile

    @Synchronized
    fun start(reconcile: (HookProfiles) -> Boolean = { false }) {
        if (worker != null) return
        val current = Worker(reconcile)
        worker = current
        current.requestRefresh()
    }

    fun refreshSoon() {
        worker?.requestRefresh()
    }

    @Synchronized
    fun stopForReload(): Boolean {
        val current = worker ?: return true
        val stopped = try {
            refreshLock.tryLock(2, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return false
        }
        if (!stopped) return false
        try {
            worker = null
            current.close()
            return true
        } finally {
            refreshLock.unlock()
        }
    }

    private inner class Worker(private val reconcile: (HookProfiles) -> Boolean) {
        private val executor = ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "GuiseDeviceProfile").apply { isDaemon = true }
        }.apply {
            removeOnCancelPolicy = true
            setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
        }
        private val queued = AtomicBoolean(false)
        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> requestRefresh(notified = true) }
        private var preferences: SharedPreferences? = null
        private var listening = false
        private var deviceRevision: String? = null
        private var timer: ScheduledFuture<*>? = null
        private var lastFailure: String? = null

        fun requestRefresh(notified: Boolean = false) {
            if (worker !== this || !queued.compareAndSet(false, true)) return
            try {
                executor.execute {
                    queued.set(false)
                    refresh(notified)
                }
            } catch (_: RejectedExecutionException) {
                queued.set(false)
            }
        }

        private fun refresh(notified: Boolean = false): Unit = refreshLock.withLock {
            if (worker !== this) return@withLock
            timer?.cancel(false)
            val retry = try {
                val remote = preferences ?: openPreferences().also {
                    preferences = it
                    listening = runCatching { it.registerOnSharedPreferenceChangeListener(listener) }.isSuccess
                    runtime.debug("Device preferences connected in ${runtime.packageName}; listener=$listening")
                }
                // Read the revision first so a concurrent write cannot tag an older snapshot as current.
                val revision = SharedPreferenceModuleStore.deviceRevision(remote)
                if (revision == null || revision != deviceRevision) {
                    val json = SharedPreferenceModuleStore.configurationJson(remote)
                    if (json != configurationJson) {
                        configuration = decode(json)
                        configurationJson = json
                        runtime.debug("Device profile refreshed in ${runtime.packageName}; notified=$notified")
                    }
                    deviceRevision = revision
                }
                val reconcileAgain = reconcile(profile)
                lastFailure = null
                reconcileAgain || !listening
            } catch (error: Exception) {
                configuration = EMPTY
                configurationJson = null
                disconnect()
                val failure = error.javaClass.name
                if (failure != lastFailure) runtime.warn("Device profile unavailable", error)
                runCatching { reconcile(HookProfiles.Empty) }.onFailure {
                    if (failure != lastFailure) runtime.warn("Cannot restore device profile", it)
                }
                lastFailure = failure
                true
            }
            val interval = if (retry) RETRY_SECONDS else WATCHDOG_SECONDS
            timer = executor.schedule({ refresh() }, interval, TimeUnit.SECONDS)
        }

        fun close() {
            disconnect()
            timer?.cancel(false)
            executor.shutdown()
        }

        private fun disconnect() {
            if (listening) runCatching { preferences?.unregisterOnSharedPreferenceChangeListener(listener) }
                .onFailure { runtime.warn("Cannot unregister the device preference listener", it) }
            listening = false
            preferences = null
            deviceRevision = null
        }
    }

    private companion object {
        val EMPTY = DeviceConfiguration(HookProfiles.Empty, null)
        const val RETRY_SECONDS = 1L
        const val WATCHDOG_SECONDS = 10L
    }

    private fun decode(value: String?): DeviceConfiguration = value?.let {
        val configuration = runtimeConfigurationJson.decodeFromString<DeviceRuntimeConfiguration>(it)
        val replay = configuration.environmentReplay
        val satellites = if (runtime.packageName == DeviceServiceScope.SYSTEM && Build.VERSION.SDK_INT >= 30) {
            replay?.satellites?.let { frame ->
                runCatching { createSatelliteStatus(frame) }
                    .onFailure { error -> runtime.warn("Could not prepare recorded satellite status", error) }
                    .getOrNull()
            }
        } else null
        val measurements = if (runtime.packageName == DeviceServiceScope.SYSTEM && Build.VERSION.SDK_INT >= 33) {
            replay?.gnssMeasurements?.let { epoch ->
                runCatching { GnssReplayEvent.create(epoch) }
                    .onFailure { error -> runtime.warn("Could not prepare recorded GNSS measurements", error) }
                    .getOrNull()
            }
        } else null
        DeviceConfiguration(configuration.activeDeviceProfile, replay, satellites, measurements)
    } ?: EMPTY

    @RequiresApi(30)
    private fun createSatelliteStatus(frame: List<ReplaySatellite>): GnssStatus {
        val builder = GnssStatus.Builder()
        frame.forEach { satellite ->
            builder.addSatellite(
                satellite.constellation, satellite.svid, satellite.cn0DbHz,
                satellite.elevationDegrees, satellite.azimuthDegrees,
                satellite.hasEphemeris, satellite.hasAlmanac, satellite.usedInFix,
                satellite.carrierFrequencyHz != null, satellite.carrierFrequencyHz ?: 0f,
                satellite.basebandCn0DbHz != null, satellite.basebandCn0DbHz ?: 0f,
            )
        }
        return builder.build()
    }
}
