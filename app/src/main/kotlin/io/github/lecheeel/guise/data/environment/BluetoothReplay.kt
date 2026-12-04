package io.github.lecheeel.guise.data.environment

import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import io.github.lecheeel.guise.hook.profile.ReplayBluetoothAdvertisement
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.UUID

internal fun EnvironmentReading<List<BleObservation>>.bluetoothReplay(): List<ReplayBluetoothAdvertisement>? {
    if (status == ReadingStatus.EMPTY) return emptyList()
    if (status != ReadingStatus.CAPTURED && status != ReadingStatus.CACHED) return null
    var remainingBytes = 49_152
    return data.orEmpty().asSequence().mapNotNull { it.toAdvertisement() }
        .distinctBy { it.address to it.payloadHex }
        .take(128).takeWhile {
            remainingBytes -= it.payloadHex.length / 2
            remainingBytes >= 0
        }.toList().takeIf { it.isNotEmpty() }
}

private val addressPattern = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")
private val unusableAddresses = setOf("00:00:00:00:00:00", "02:00:00:00:00:00", "FF:FF:FF:FF:FF:FF")
private const val MAX_ADVERTISEMENT_BYTES = 1_650

private fun BleObservation.toAdvertisement(): ReplayBluetoothAdvertisement? {
    val mac = address.uppercase(Locale.ROOT)
    if (!addressPattern.matches(mac) || mac in unusableAddresses || rssiDbm !in -127..20) return null
    val payload = advertisementHex?.hexBytes(MAX_ADVERTISEMENT_BYTES)?.takeIf { it.isAdvertisement() }
        ?: restoreAdvertisement()
    return ReplayBluetoothAdvertisement(
        address = mac,
        rssiDbm = rssiDbm,
        txPowerDbm = txPowerDbm?.takeIf { it in -127..126 },
        connectable = connectable,
        payloadHex = payload.toHexString(),
        legacy = legacy,
        primaryPhy = primaryPhy.takeIf { it == 1 || it == 3 } ?: 1,
        secondaryPhy = secondaryPhy.takeIf { it in 0..3 } ?: 0,
        advertisingSid = advertisingSid.takeIf { it in 0..15 } ?: 255,
        periodicAdvertisingInterval = periodicAdvertisingInterval.takeIf { it in 6..65535 } ?: 0,
        addressType = addressType?.takeIf { it == BluetoothDevice.ADDRESS_TYPE_PUBLIC || it == BluetoothDevice.ADDRESS_TYPE_RANDOM },
        dataStatus = if (dataStatus == ScanResult.DATA_TRUNCATED) ScanResult.DATA_TRUNCATED else ScanResult.DATA_COMPLETE,
    )
}

private fun ByteArray.isAdvertisement(): Boolean {
    var index = 0
    while (index < size) {
        val length = this[index].toInt() and 0xff
        index++
        if (length == 0) return (index until size).all { this[it] == 0.toByte() }
        if (index + length > size) return false
        index += length
    }
    return true
}

// Older records stored the fields decoded by ScanRecord. Rebuild the advertisement with
// those fields so scanner filters and beacon libraries can consume it normally.
private fun BleObservation.restoreAdvertisement(): ByteArray {
    val output = ByteArrayOutputStream()
    fun put(type: Int, bytes: ByteArray) {
        if (bytes.size > 254 || output.size() + bytes.size + 2 > MAX_ADVERTISEMENT_BYTES) return
        output.write(bytes.size + 1)
        output.write(type)
        output.write(bytes)
    }
    advertisedName?.encodeToByteArray()?.takeIf { it.size in 1..254 }?.let { put(0x09, it) }
    txPowerDbm?.takeIf { it in -127..126 }?.let { put(0x0A, byteArrayOf(it.toByte())) }
    serviceUuids.take(24).mapNotNull(String::bluetoothUuid).groupBy(ByteArray::size).forEach { (size, uuids) ->
        val type = when (size) {
            2 -> 0x03
            4 -> 0x05
            else -> 0x07
        }
        uuids.chunked(254 / size).forEach { chunk ->
            put(type, ByteArray(chunk.size * size).also { data ->
                chunk.forEachIndexed { index, uuid -> uuid.copyInto(data, index * size) }
            })
        }
    }
    manufacturerData.entries.take(24).forEach { (company, hex) ->
        if (company !in 0..65535) return@forEach
        val bytes = hex.hexBytes(252) ?: return@forEach
        put(0xFF, byteArrayOf(company.toByte(), (company ushr 8).toByte()) + bytes)
    }
    serviceData.entries.take(24).forEach { (key, hex) ->
        val uuid = key.bluetoothUuid() ?: return@forEach
        val bytes = hex.hexBytes(254 - uuid.size) ?: return@forEach
        val type = when (uuid.size) {
            2 -> 0x16
            4 -> 0x20
            else -> 0x21
        }
        put(type, uuid + bytes)
    }
    return output.toByteArray()
}

private fun String.hexBytes(maximum: Int): ByteArray? {
    if (length > maximum * 2 || length % 2 != 0) return null
    return runCatching { hexToByteArray() }.getOrNull()
}

private fun String.bluetoothUuid(): ByteArray? {
    if (length != 36) return null
    val uuid = runCatching { UUID.fromString(this) }.getOrNull() ?: return null
    if (!uuid.toString().equals(this, ignoreCase = true)) return null
    val prefix = uuid.mostSignificantBits ushr 32
    if (uuid.leastSignificantBits == -9223371485494954757L && uuid.mostSignificantBits.toInt() == 0x1000) {
        val size = if (prefix <= 65535) 2 else 4
        return ByteArray(size) { (prefix ushr (it * 8)).toByte() }
    }
    return ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array().reversedArray()
}
