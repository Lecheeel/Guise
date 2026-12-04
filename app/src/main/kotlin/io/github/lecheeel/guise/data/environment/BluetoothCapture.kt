package io.github.lecheeel.guise.data.environment

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

@SuppressLint("MissingPermission")
internal suspend fun captureBluetooth(context: Context): EnvironmentReading<List<BleObservation>> = captureReading {
    val allowed = if (Build.VERSION.SDK_INT >= 31) {
        context.hasPermission(Manifest.permission.BLUETOOTH_SCAN) &&
            context.hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
    } else context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    if (!allowed) return@captureReading EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED)
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        ?: return@captureReading EnvironmentReading(ReadingStatus.UNSUPPORTED)
    if (!adapter.isEnabled) return@captureReading EnvironmentReading(ReadingStatus.DISABLED)
    val scanner = adapter.bluetoothLeScanner ?: return@captureReading EnvironmentReading(ReadingStatus.UNAVAILABLE)

    val devices = linkedMapOf<Pair<String, String?>, BleObservation>()
    val failed = CompletableDeferred<Int>()
    val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) { add(result) }
        override fun onBatchScanResults(results: MutableList<ScanResult>) { results.forEach(::add) }
        override fun onScanFailed(errorCode: Int) { failed.complete(errorCode) }

        private fun add(result: ScanResult) {
            val observation = runCatching { result.observation() }.getOrNull() ?: return
            val key = observation.address to observation.beacon?.identifier
            if (key in devices || devices.size < MAX_DEVICES) devices[key] = observation
        }
    }
    scanner.startScan(emptyList(), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
    val error = try {
        withTimeoutOrNull(8_000L) { failed.await() }
    } finally {
        try {
            scanner.stopScan(callback)
        } catch (_: SecurityException) {
            // The system stops delivery when the scan permission is revoked.
        } catch (_: IllegalStateException) {
            // The adapter was switched off while scanning.
        }
    }
    when {
        devices.isNotEmpty() -> EnvironmentReading(ReadingStatus.CAPTURED, devices.values.sortedByDescending { it.rssiDbm })
        error != null -> EnvironmentReading(ReadingStatus.UNAVAILABLE)
        else -> EnvironmentReading(ReadingStatus.EMPTY)
    }
}

@SuppressLint("MissingPermission")
private fun ScanResult.observation(): BleObservation {
    val record = scanRecord
    val manufacturer = buildMap {
        val data = record?.manufacturerSpecificData ?: return@buildMap
        for (index in 0 until data.size().coerceAtMost(MAX_PAYLOADS)) {
            put(data.keyAt(index), data.valueAt(index))
        }
    }
    val service = record?.serviceData.orEmpty().entries.take(MAX_PAYLOADS)
        .associate { (uuid, bytes) -> uuid.toString() to bytes }
    return BleObservation(
        address = device.address,
        advertisedName = record?.deviceName,
        rssiDbm = rssi,
        txPowerDbm = txPower.takeUnless { it == ScanResult.TX_POWER_NOT_PRESENT }
            ?: record?.txPowerLevel?.takeUnless { it == Int.MIN_VALUE },
        connectable = isConnectable,
        serviceUuids = record?.serviceUuids.orEmpty().take(MAX_PAYLOADS).map { it.toString() },
        manufacturerData = manufacturer.mapValues { (_, bytes) -> bytes.boundedHex() },
        serviceData = service.mapValues { (_, bytes) -> bytes.boundedHex() },
        elapsedRealtimeNanos = timestampNanos,
        beacon = decodeBeacon(manufacturer, service),
        advertisementHex = record?.bytes?.takeIf { it.size <= 1_650 }?.toHexString(),
        legacy = isLegacy,
        primaryPhy = primaryPhy,
        secondaryPhy = secondaryPhy,
        advertisingSid = advertisingSid,
        periodicAdvertisingInterval = periodicAdvertisingInterval,
        addressType = if (Build.VERSION.SDK_INT >= 35) device.addressType else null,
        dataStatus = dataStatus,
    )
}

internal fun decodeBeacon(manufacturer: Map<Int, ByteArray>, service: Map<String, ByteArray>): BeaconObservation? {
    manufacturer[0x004c]?.takeIf { it.size >= 23 && it.unsigned(0) == 0x02 && it.unsigned(1) == 0x15 }?.let {
        val uuid = it.copyOfRange(2, 18).toHexString()
        return BeaconObservation(
            format = "iBeacon",
            identifier = listOf(
                uuid.substring(0, 8), uuid.substring(8, 12), uuid.substring(12, 16),
                uuid.substring(16, 20), uuid.substring(20, 32),
            ).joinToString("-"),
            major = it.unsigned(18) * 256 + it.unsigned(19),
            minor = it.unsigned(20) * 256 + it.unsigned(21),
            calibratedPowerDbm = it[22].toInt(),
        )
    }
    manufacturer.values.firstOrNull { it.size >= 24 && it.unsigned(0) == 0xbe && it.unsigned(1) == 0xac }?.let {
        return BeaconObservation("AltBeacon", it.copyOfRange(2, 22).toHexString(), calibratedPowerDbm = it[22].toInt())
    }
    val data = service["0000feaa-0000-1000-8000-00805f9b34fb"] ?: return null
    if (data.isEmpty()) return null
    return when (data.unsigned(0)) {
        0x00 -> if (data.size >= 18) BeaconObservation(
            "Eddystone-UID", data.copyOfRange(2, 18).toHexString(), calibratedPowerDbm = data[1].toInt(),
        ) else null
        0x10 -> if (data.size >= 3) BeaconObservation(
            "Eddystone-URL", data.copyOfRange(2, data.size).boundedHex(), calibratedPowerDbm = data[1].toInt(),
        ) else null
        0x20 -> if (data.size >= 14) BeaconObservation("Eddystone-TLM", data.boundedHex()) else null
        0x30 -> if (data.size >= 10) BeaconObservation(
            "Eddystone-EID", data.copyOfRange(2, 10).toHexString(), calibratedPowerDbm = data[1].toInt(),
        ) else null
        else -> null
    }
}

private fun ByteArray.unsigned(index: Int) = this[index].toInt() and 0xff
private fun ByteArray.boundedHex() = toHexString(endIndex = size.coerceAtMost(256))
private const val MAX_DEVICES = 128
private const val MAX_PAYLOADS = 24
