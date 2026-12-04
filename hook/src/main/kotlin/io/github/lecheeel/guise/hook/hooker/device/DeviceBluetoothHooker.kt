package io.github.lecheeel.guise.hook.hooker.device

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.SystemClock
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.BuildConfig
import io.github.lecheeel.guise.hook.profile.ReplayBluetoothAdvertisement
import io.github.lecheeel.guise.hook.util.HookRuntime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import java.util.function.Predicate

@RequiresApi(34)
internal class DeviceBluetoothHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
    private var inheritedTrackingState: String? = null,
) {
    private val parseRecord by lazy {
        ScanRecord::class.java.getDeclaredMethod("parseFromBytes", ByteArray::class.java).apply { isAccessible = true }
    }

    private val tracker = BluetoothAdvertisementTracker<Advertisement>()
    private val trackingDispatchDepth = ThreadLocal.withInitial { 0 }
    @Volatile private var active: Replay? = null
    @Volatile private var trackingDispatchHooked = false
    private var trackingOwner: Any? = null
    private var preparedFor: List<ReplayBluetoothAdvertisement>? = null
    private var prepared = emptyList<Advertisement>()
    private var nextDispatchAt = 0L
    private var lastFailure: String? = null
    private var trackingClientsLogged = false
    private var trackingClientLogged = false
    private var trackingDecisionLogged = false

    fun trackingStateForReload(): String? {
        val snapshots = tracker.snapshot()
        if (snapshots.isEmpty()) return null
        return Json.encodeToString(snapshots.map { state ->
            PersistedTrackingEntry(
                scannerId = state.key.scannerId,
                address = state.key.address,
                advertisement = state.advertisement.value,
                matchLost = state.matchLost,
                sightings = state.sightings,
                firstReported = state.firstReported,
                lastSeenMillis = state.lastSeenMillis,
            )
        })
    }

    fun install() {
        val platform = BluetoothScanDispatch.find(runtime) ?: return
        if (!runtime.around(platform.onNativeResult) { chain ->
            if (active?.owner === chain.thisObject) null else chain.proceed()
        }) return

        trackingDispatchHooked = platform.onTrackingResult?.let { method ->
            runtime.around(method) { chain ->
                if (active?.owner === chain.thisObject && trackingDispatchDepth.get() == 0) null else chain.proceed()
            }
        } == true
        if (BuildConfig.DEBUG) {
            runtime.debug(
                "Bluetooth match tracking hooked=$trackingDispatchHooked; ${platform.matchTrackingSupportSummary}",
            )
        }

        platform.fullBatch?.let { method ->
            runtime.before(method) { chain ->
                val replay = active?.takeIf { it.owner === chain.thisObject } ?: return@before null
                val client = chain.args[0] ?: return@before null
                val denylist = platform.fullBatchDenylist(replay.owner, client)
                val rows = batch(replay.entries, platform.usesLegacyScan(client), denylist) ?: return@before null
                // Android still applies per-client permissions, association and scan filters.
                arrayOf(client, rows)
            }
        }
        platform.parseBatch?.let { method ->
            runtime.around(method) { chain ->
                val replay = active?.takeIf { it.owner === chain.thisObject }
                if (replay == null || chain.args[1] != BATCH_TRUNCATED) return@around chain.proceed()
                val rows = runCatching {
                    val emptyRecord = parseRecord.invoke(null, byteArrayOf()) as ScanRecord
                    batch(replay.entries, legacyOnly = false, platform.denylist(replay.owner), emptyRecord)
                }.getOrNull()
                rows ?: chain.proceed()
            }
        }

        source.start { reconcile(platform) }
        runtime.debug("Bluetooth LE replay attached to ${platform.dispatchResult.declaringClass.name}")
    }

    private fun reconcile(platform: BluetoothScanDispatch): Boolean {
        val saved = source.configuration.replay?.bluetooth
        if (saved == null) {
            val owner = active?.owner ?: platform.currentOwner()
            active = null
            preparedFor = null
            prepared = emptyList()
            lastFailure = null
            if (owner == null) {
                tracker.clear()
                trackingOwner = null
                return false
            }
            if (trackingOwner !== owner) {
                tracker.clear()
                trackingOwner = owner
            }
            restoreTrackingState(owner)
            val clients = platform.regularClients(owner).orEmpty()
            tracker.removeInactiveScanners(clients.mapNotNull { it?.let(platform::scannerId) }.toSet())
            expireTracking(platform, owner, clients, SystemClock.elapsedRealtime())
            if (tracker.isEmpty) trackingOwner = null
            return !tracker.isEmpty
        }
        try {
            if (saved !== preparedFor) {
                prepared = saved.map { value ->
                    val bytes = value.payloadHex.hexToByteArray()
                    val record = parseRecord.invoke(null, bytes) as ScanRecord
                    Advertisement(value, bytes, record)
                }
                preparedFor = saved
            }
            val owner = platform.currentOwner()
            if (owner == null) {
                active = null
                return true
            }
            if (trackingOwner !== owner) {
                tracker.clear()
                trackingOwner = owner
            }
            restoreTrackingState(owner)
            val clients = platform.regularClients(owner) ?: run {
                active = null
                return true
            }
            if (BuildConfig.DEBUG && !trackingClientsLogged) {
                val scannerIds = clients.mapNotNull { it?.let(platform::scannerId) }.joinToString()
                runtime.debug(
                    "Bluetooth match tracking clients=${clients.size}, scannerIds=$scannerIds, " +
                        "supported=${platform.supportsMatchTracking}",
                )
                trackingClientsLogged = true
            }
            if (active?.owner !== owner || active?.entries !== prepared) {
                active = Replay(owner, prepared)
                nextDispatchAt = 0
            }
            val now = SystemClock.elapsedRealtime()
            tracker.removeInactiveScanners(clients.mapNotNull { it?.let(platform::scannerId) }.toSet())
            if (clients.isNotEmpty() && now >= nextDispatchAt) {
                nextDispatchAt = now + DISPATCH_INTERVAL_MS
                prepared.forEach { entry ->
                    val value = entry.value
                    platform.dispatchResult.invoke(
                        owner, entry.eventType, entry.addressType, value.address, value.primaryPhy,
                        value.secondaryPhy, value.advertisingSid, value.txPowerDbm ?: ScanResult.TX_POWER_NOT_PRESENT,
                        value.rssiDbm, value.periodicAdvertisingInterval, entry.bytes, value.address,
                    )
                    updateTracking(platform, owner, clients, entry, now)
                }
            }
            expireTracking(platform, owner, clients, now)
            lastFailure = null
        } catch (error: Exception) {
            active = null
            val failure = error.cause?.javaClass?.name ?: error.javaClass.name
            if (failure != lastFailure) runtime.warn("Bluetooth LE scan replay unavailable", error)
            lastFailure = failure
        }
        return true
    }

    private fun restoreTrackingState(owner: Any) {
        val serialized = inheritedTrackingState ?: return
        inheritedTrackingState = null
        runCatching {
            val snapshots = Json.decodeFromString<List<PersistedTrackingEntry>>(serialized).mapNotNull { state ->
                runCatching {
                    val bytes = state.advertisement.payloadHex.hexToByteArray()
                    val record = parseRecord.invoke(null, bytes) as ScanRecord
                    val advertisement = Advertisement(state.advertisement, bytes, record)
                    BluetoothAdvertisementTracker.Snapshot(
                        key = BluetoothAdvertisementTracker.Key(state.scannerId, state.address),
                        advertisement = advertisement,
                        matchLost = state.matchLost,
                        sightings = state.sightings,
                        firstReported = state.firstReported,
                        lastSeenMillis = state.lastSeenMillis,
                    )
                }.getOrNull()
            }
            tracker.restore(snapshots)
            trackingOwner = owner
            if (BuildConfig.DEBUG) runtime.debug("Restored ${snapshots.size} Bluetooth match-tracking entries after hot reload")
        }.onFailure { runtime.warn("Could not restore Bluetooth match tracking after hot reload", it) }
    }

    private fun updateTracking(
        platform: BluetoothScanDispatch,
        owner: Any,
        clients: Collection<*>,
        advertisement: Advertisement,
        nowMillis: Long,
    ) {
        if (!trackingDispatchHooked || !platform.supportsMatchTracking) return
        clients.forEach { client ->
            client ?: return@forEach
            val callbackType = platform.callbackType(client)
            val firstMatch = callbackType and ScanSettings.CALLBACK_TYPE_FIRST_MATCH != 0
            val matchLost = callbackType and ScanSettings.CALLBACK_TYPE_MATCH_LOST != 0
            if (!firstMatch && !matchLost) return@forEach
            val scannerId = platform.scannerId(client) ?: return@forEach
            if (BuildConfig.DEBUG && !trackingClientLogged) {
                runtime.debug(
                    "Bluetooth match scan client=$scannerId callbackType=$callbackType " +
                        "firstMatch=$firstMatch matchLost=$matchLost",
                )
                trackingClientLogged = true
            }
            if (platform.usesLegacyScan(client) && !advertisement.value.legacy) return@forEach
            val result = scanResult(advertisement, legacy = platform.usesLegacyScan(client)) ?: return@forEach
            val rejection = platform.trackingResultRejection(owner, client, result, advertisement.value.address)
            if (rejection != null) {
                if (BuildConfig.DEBUG && !trackingDecisionLogged) {
                    runtime.debug(
                        "Bluetooth match replay rejected by $rejection; " +
                            platform.trackingPermissionDetails(owner, client),
                    )
                    trackingDecisionLogged = true
                }
                return@forEach
            }
            if (BuildConfig.DEBUG && !trackingDecisionLogged) {
                runtime.debug("Bluetooth match replay passed Android permission, location policy, and scan filters")
                trackingDecisionLogged = true
            }
            val key = BluetoothAdvertisementTracker.Key(scannerId, advertisement.value.address)
            if (tracker.observe(
                    key = key,
                    advertisement = advertisement,
                    firstMatch = firstMatch,
                    matchLost = matchLost,
                    requiredSightings = platform.requiredSightings(client),
                    nowMillis = nowMillis,
                )
            ) {
                dispatchTracking(platform, owner, key, advertisement, TRACK_FOUND)
            }
        }
    }

    private fun expireTracking(
        platform: BluetoothScanDispatch,
        owner: Any,
        clients: Collection<*>,
        nowMillis: Long,
    ) {
        if (!trackingDispatchHooked || !platform.supportsMatchTracking) {
            tracker.clear()
            return
        }
        val clientsById = clients.mapNotNull { client ->
            client?.let { platform.scannerId(it)?.let { scannerId -> scannerId to it } }
        }.toMap()
        tracker.expire(nowMillis, MATCH_LOST_TIMEOUT_MS).forEach { lost ->
            val client = clientsById[lost.key.scannerId] ?: return@forEach
            val callbackType = platform.callbackType(client)
            if (callbackType and ScanSettings.CALLBACK_TYPE_MATCH_LOST == 0) return@forEach
            if (platform.usesLegacyScan(client) && !lost.advertisement.value.legacy) return@forEach
            val result = scanResult(lost.advertisement, legacy = platform.usesLegacyScan(client)) ?: return@forEach
            if (platform.permitsTrackingResult(owner, client, result, lost.key.address)) {
                dispatchTracking(platform, owner, lost.key, lost.advertisement, TRACK_LOST)
            }
        }
    }

    private fun dispatchTracking(
        platform: BluetoothScanDispatch,
        owner: Any,
        key: BluetoothAdvertisementTracker.Key,
        advertisement: Advertisement,
        state: Int,
    ) {
        val value = advertisement.value
        val depth = trackingDispatchDepth.get() ?: 0
        trackingDispatchDepth.set(depth + 1)
        try {
            platform.dispatchTrackingResult(
                owner, key.scannerId, value.address, advertisement.addressType, advertisement.bytes,
                value.txPowerDbm, value.rssiDbm, state,
            )
            if (BuildConfig.DEBUG) runtime.debug("Dispatched Bluetooth match state=$state scanner=${key.scannerId}")
        } finally {
            if (depth == 0) trackingDispatchDepth.remove() else trackingDispatchDepth.set(depth)
        }
    }

    @Suppress("DEPRECATION")
    private fun scanResult(advertisement: Advertisement, legacy: Boolean): ScanResult? {
        val value = advertisement.value
        if (legacy && !value.legacy) return null
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return null
        val bytes = if (legacy) advertisement.bytes.copyOfRange(0, advertisement.bytes.size.coerceAtMost(62))
        else advertisement.bytes
        val device = adapter.getRemoteLeDevice(value.address, advertisement.addressType)
        val record = parseRecord.invoke(null, bytes) as ScanRecord
        return ScanResult(
            device, advertisement.eventType, value.primaryPhy, value.secondaryPhy, value.advertisingSid,
            value.txPowerDbm ?: ScanResult.TX_POWER_NOT_PRESENT, value.rssiDbm, value.periodicAdvertisingInterval,
            record, SystemClock.elapsedRealtimeNanos(),
        )
    }

    @Suppress("DEPRECATION")
    private fun batch(
        entries: List<Advertisement>,
        legacyOnly: Boolean,
        denylist: Predicate<ScanResult>?,
        truncatedRecord: ScanRecord? = null,
    ): Set<ScanResult>? {
        if (entries.isEmpty()) return emptySet()
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return null
        val timestamp = SystemClock.elapsedRealtimeNanos()
        return buildSet {
            entries.forEach { entry ->
                val value = entry.value
                if (legacyOnly && !value.legacy) return@forEach
                val device = adapter.getRemoteLeDevice(value.address, entry.addressType)
                val result = ScanResult(
                    device, entry.eventType, value.primaryPhy, value.secondaryPhy, value.advertisingSid,
                    value.txPowerDbm ?: ScanResult.TX_POWER_NOT_PRESENT, value.rssiDbm, value.periodicAdvertisingInterval,
                    entry.record, timestamp,
                )
                if (denylist?.test(result) == true) return@forEach
                add(if (truncatedRecord == null) result else ScanResult(device, truncatedRecord, value.rssiDbm, timestamp))
            }
        }
    }

    private data class Replay(val owner: Any, val entries: List<Advertisement>)

    private class Advertisement(val value: ReplayBluetoothAdvertisement, val bytes: ByteArray, val record: ScanRecord) {
        val addressType = value.addressType ?: BluetoothDevice.ADDRESS_TYPE_PUBLIC
        val eventType = (if (value.connectable) EVENT_CONNECTABLE else 0) or
            (if (value.legacy) EVENT_LEGACY else 0) or (value.dataStatus shl EVENT_DATA_STATUS_SHIFT)
    }

    @Serializable
    private data class PersistedTrackingEntry(
        val scannerId: Int,
        val address: String,
        val advertisement: ReplayBluetoothAdvertisement,
        val matchLost: Boolean,
        val sightings: Int,
        val firstReported: Boolean,
        val lastSeenMillis: Long,
    )

    private companion object {
        const val EVENT_CONNECTABLE = 1
        const val EVENT_LEGACY = 16
        const val EVENT_DATA_STATUS_SHIFT = 5
        const val BATCH_TRUNCATED = 1
        const val DISPATCH_INTERVAL_MS = 1_000L
        const val MATCH_LOST_TIMEOUT_MS = 10_000L
        const val TRACK_FOUND = 0
        const val TRACK_LOST = 1
    }
}
