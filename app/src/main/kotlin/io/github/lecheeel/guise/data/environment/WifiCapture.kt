package io.github.lecheeel.guise.data.environment

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
internal suspend fun captureWifi(context: Context): EnvironmentReading<List<WifiObservation>> = captureReading {
    if (!context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
        return@captureReading EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED)
    }
    val wifi = context.getSystemService(WifiManager::class.java)
        ?: return@captureReading EnvironmentReading(ReadingStatus.UNSUPPORTED)
    val location = context.getSystemService(LocationManager::class.java)
    if ((!wifi.isWifiEnabled && !wifi.isScanAlwaysAvailable) ||
        (location != null && !LocationManagerCompat.isLocationEnabled(location))
    ) {
        return@captureReading EnvironmentReading(ReadingStatus.DISABLED)
    }

    val startedMicros = SystemClock.elapsedRealtimeNanos() / 1_000
    val scanReported = CompletableDeferred<Boolean>()
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                scanReported.complete(intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false))
            }
        }
    }
    ContextCompat.registerReceiver(
        context,
        receiver,
        IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
        ContextCompat.RECEIVER_EXPORTED,
    )
    try {
        if (wifi.startScan()) withTimeoutOrNull(5_000L) { scanReported.await() }
    } finally {
        context.unregisterReceiver(receiver)
    }

    val observations = wifi.scanResults.orEmpty().asSequence().sortedByDescending { it.level }.mapNotNull { result ->
        val bssid = result.BSSID?.lowercase(Locale.ROOT)
            ?.takeUnless { it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" }
            ?: return@mapNotNull null
        WifiObservation(
            result.SSID?.takeUnless { it.isBlank() || it.equals("<unknown ssid>", ignoreCase = true) },
            bssid, result.frequency, result.level, result.capabilities, result.timestamp,
        )
    }.distinctBy { it.bssid }.take(128).toList()
    when {
        observations.isEmpty() -> EnvironmentReading(ReadingStatus.EMPTY)
        observations.none { it.elapsedRealtimeMicros >= startedMicros } ->
            EnvironmentReading(ReadingStatus.CACHED, observations)
        else -> EnvironmentReading(ReadingStatus.CAPTURED, observations)
    }
}
