package io.github.lecheeel.guise.hook.hooker.device

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.os.SystemClock
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.profile.ReplayBluetoothAdvertisement
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.function.Predicate

@RequiresApi(34)
internal class DeviceBluetoothHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
) {
    private val parseRecord by lazy {
        ScanRecord::class.java.getDeclaredMethod("parseFromBytes", ByteArray::class.java).apply { isAccessible = true }
    }

    @Volatile private var active: Replay? = null
    private var preparedFor: List<ReplayBluetoothAdvertisement>? = null
    private var prepared = emptyList<Advertisement>()
    private var nextDispatchAt = 0L
    private var lastFailure: String? = null

    fun install() {
        val platform = BluetoothScanDispatch.find(runtime) ?: return
        if (!runtime.around(platform.onNativeResult) { chain ->
            if (active?.owner === chain.thisObject) null else chain.proceed()
        }) return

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
            active = null
            preparedFor = null
            prepared = emptyList()
            lastFailure = null
            return false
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
            val hasClients = owner?.let(platform::hasRegularClients)
            if (owner == null || hasClients == null) {
                active = null
                return true
            }
            if (active?.owner !== owner || active?.entries !== prepared) {
                active = Replay(owner, prepared)
                nextDispatchAt = 0
            }
            val now = SystemClock.elapsedRealtime()
            if (hasClients && now >= nextDispatchAt) {
                nextDispatchAt = now + DISPATCH_INTERVAL_MS
                prepared.forEach { entry ->
                    val value = entry.value
                    platform.dispatchResult.invoke(
                        owner, entry.eventType, entry.addressType, value.address, value.primaryPhy,
                        value.secondaryPhy, value.advertisingSid, value.txPowerDbm ?: ScanResult.TX_POWER_NOT_PRESENT,
                        value.rssiDbm, value.periodicAdvertisingInterval, entry.bytes, value.address,
                    )
                }
            }
            lastFailure = null
        } catch (error: Exception) {
            active = null
            val failure = error.cause?.javaClass?.name ?: error.javaClass.name
            if (failure != lastFailure) runtime.warn("Bluetooth LE scan replay unavailable", error)
            lastFailure = failure
        }
        return true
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

    private companion object {
        const val EVENT_CONNECTABLE = 1
        const val EVENT_LEGACY = 16
        const val EVENT_DATA_STATUS_SHIFT = 5
        const val BATCH_TRUNCATED = 1
        const val DISPATCH_INTERVAL_MS = 1_000L
    }
}
