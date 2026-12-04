package io.github.lecheeel.guise

import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.charset.StandardCharsets
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class BluetoothMatchReplayTest {
    @Test
    fun firstMatchAndMatchLostSurviveApi102HotReload() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "BLE scan, connect, and location permissions must already be granted to the Guise test target",
            context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED,
        )
        val status = shellApi("status")
        assumeTrue(status.optJSONObject("framework")?.optInt("apiVersion") == 102)

        val approved = shellApi("framework.diagnostics").getJSONArray("approvedPackages")
            .let { array -> (0 until array.length()).map(array::getString) }
        assumeTrue(DeviceServicePackages.BLUETOOTH in approved)

        val stateMethods = listOf("settings.get", "device.get", "profiles.list", "camera.get", "replay.get")
        val before = stateMethods.associateWith { shellApi(it).toString() }
        assumeTrue(shellApi("replay.get").isNull("recordId"))

        val now = System.currentTimeMillis()
        val recordId = "$now-${UUID.randomUUID()}.json"
        val directory = File(context.noBackupFilesDir, "environment").apply { check(isDirectory || mkdirs()) }
        val record = File(directory, recordId)
        record.writeText(
            """{"startedAtMillis":$now,"finishedAtMillis":${now + 10},"wifi":{"status":"UNAVAILABLE"},"gps":{"status":"UNAVAILABLE"},"satellites":{"status":"UNAVAILABLE"},"gnssMeasurements":{"status":"UNAVAILABLE"},"cells":{"status":"UNAVAILABLE"},"carriers":{"status":"UNAVAILABLE"},"bluetooth":{"status":"CAPTURED","data":[{"address":"CE:80:71:52:47:01","advertisedName":"Guise tracking fixture","rssiDbm":-51,"txPowerDbm":-8,"connectable":false,"serviceUuids":[],"manufacturerData":{"4660":"4755495345"},"serviceData":{},"elapsedRealtimeNanos":1,"beacon":null,"addressType":1}]}}""",
        )

        val events = LinkedBlockingQueue<Pair<Int, ScanResult>>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val manufacturer = result.scanRecord?.getManufacturerSpecificData(COMPANY)
                if (manufacturer != null && manufacturer.take(MANUFACTURER_PREFIX.size).toByteArray().contentEquals(MANUFACTURER_PREFIX)) {
                    events.offer(callbackType to result)
                }
            }
        }
        val scanner = checkNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner)
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_FIRST_MATCH or ScanSettings.CALLBACK_TYPE_MATCH_LOST)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .build()
        var replayStarted = false
        try {
            scanner.startScan(emptyList(), settings, callback)
            SystemClock.sleep(500)
            val replay = shellApi("replay.start", recordId)
            val scopes = replay.getJSONArray("deviceScopes").let { array -> (0 until array.length()).map(array::getString) }
            assertEquals(listOf(DeviceServicePackages.BLUETOOTH), scopes)
            replayStarted = true

            val first = nextEvent(events, ScanSettings.CALLBACK_TYPE_FIRST_MATCH, timeoutSeconds = 12)
            assertNotNull("first-match callback", first)
            assertEquals(FIXTURE_ADDRESS, first!!.device.address)
            assertEquals(-51, first.rssi)
            assertFalse("first-match is not repeated while the advertisement remains present",
                events.any { it.first == ScanSettings.CALLBACK_TYPE_FIRST_MATCH })
            assertFalse("match-lost is not sent while the advertisement remains present",
                events.any { it.first == ScanSettings.CALLBACK_TYPE_MATCH_LOST })

            val targets = shellApi("framework.diagnostics").getJSONArray("runningTargets")
            val bluetoothTarget = (0 until targets.length())
                .map(targets::getJSONObject)
                .firstOrNull { it.optString("processName") == DeviceServicePackages.BLUETOOTH }
            assertNotNull("loaded Bluetooth service target", bluetoothTarget)
            val bluetoothPid = checkNotNull(bluetoothTarget).getInt("pid")
            val reload = shellApi("reload.request", pid = bluetoothPid)
            assertEquals("SUCCEEDED", reload.getString("status"))
            assertEquals(bluetoothPid, reload.getJSONObject("target").getInt("pid"))
            SystemClock.sleep(1_500)
            assertFalse("API 102 hot reload does not repeat first-match",
                events.any { it.first == ScanSettings.CALLBACK_TYPE_FIRST_MATCH })
            assertFalse("API 102 hot reload does not lose a present advertisement",
                events.any { it.first == ScanSettings.CALLBACK_TYPE_MATCH_LOST })

            shellApi("replay.stop", recordId)
            replayStarted = false
            val lost = nextEvent(events, ScanSettings.CALLBACK_TYPE_MATCH_LOST, timeoutSeconds = 15)
            assertNotNull("match-lost callback after the replay stops", lost)
            assertEquals(FIXTURE_ADDRESS, lost!!.device.address)
            assertEquals(-51, lost.rssi)
            assertFalse("stopped replay does not emit another first-match",
                events.any { it.first == ScanSettings.CALLBACK_TYPE_FIRST_MATCH })
        } finally {
            if (replayStarted) shellApi("replay.stop", recordId)
            scanner.stopScan(callback)
            check(record.delete())
        }

        val after = stateMethods.associateWith { shellApi(it).toString() }
        assertEquals(before, after)
        val afterApproved = shellApi("framework.diagnostics").getJSONArray("approvedPackages")
            .let { array -> (0 until array.length()).map(array::getString) }
        assertEquals(approved, afterApproved)
    }

    private fun nextEvent(
        events: LinkedBlockingQueue<Pair<Int, ScanResult>>,
        callbackType: Int,
        timeoutSeconds: Long,
    ): ScanResult? {
        val deadline = SystemClock.elapsedRealtime() + TimeUnit.SECONDS.toMillis(timeoutSeconds)
        while (SystemClock.elapsedRealtime() < deadline) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            val event = events.poll(remaining.coerceAtLeast(1), TimeUnit.MILLISECONDS) ?: return null
            if (event.first == callbackType) return event.second
        }
        return null
    }

    private fun shellApi(method: String, recordId: String? = null, pid: Int? = null): JSONObject {
        val request = JSONObject().put("method", method)
        if (recordId != null) request.put("recordId", recordId)
        if (pid != null) request.put("pid", pid)
        val encoded = Base64.encodeToString(request.toString().toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        repeat(8) { attempt ->
            val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                "content call --uri content://io.github.lecheeel.guise.debug.api --method api --arg $encoded",
            )
            val output = ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
            val encodedResult = output.substringAfter("json=").substringBefore('}')
            val response = JSONObject(String(Base64.decode(encodedResult, Base64.NO_WRAP), StandardCharsets.UTF_8))
            if (response.optBoolean("ok")) {
                return if (response.isNull("result")) JSONObject() else response.getJSONObject("result")
            }
            val transientStartup = response.optString("message").contains("KoinApplication has not been started")
            if (!transientStartup || attempt == 7) {
                assertTrue(response.optString("message", response.toString()), false)
            }
            SystemClock.sleep(1_000)
        }
        error("Debug API retry loop exited unexpectedly")
    }

    private companion object {
        const val COMPANY = 0x1234
        const val FIXTURE_ADDRESS = "CE:80:71:52:47:01"
        val MANUFACTURER_PREFIX = byteArrayOf(0x47, 0x55, 0x49, 0x53)
    }

    private object DeviceServicePackages {
        const val BLUETOOTH = "com.android.bluetooth"
    }
}
