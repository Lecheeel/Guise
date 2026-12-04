package io.github.lecheeel.guise.data.environment

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

internal fun environmentPermissions(): Array<String> = buildList {
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.READ_PHONE_STATE)
    if (Build.VERSION.SDK_INT >= 31) {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
    }
}.toTypedArray()

internal fun Context.hasPermission(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal suspend fun <T> captureReading(read: suspend () -> EnvironmentReading<T>): EnvironmentReading<T> =
    try {
        read()
    } catch (error: CancellationException) {
        throw error
    } catch (_: SecurityException) {
        EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED)
    } catch (_: UnsupportedOperationException) {
        EnvironmentReading(ReadingStatus.UNSUPPORTED)
    } catch (_: RuntimeException) {
        EnvironmentReading(ReadingStatus.UNAVAILABLE)
    }

internal class EnvironmentCollector(context: Context) {
    private val context = context.applicationContext

    suspend fun capture(): EnvironmentSnapshot = withContext(Dispatchers.Main.immediate) {
        coroutineScope {
            val started = System.currentTimeMillis()
            val position = PositionCapture(context)
            val cellular = CellularCapture(context)
            val satellites = async { position.satellites() }
            val measurements = async { position.measurements() }
            val gps = async {
                position.fix {
                    measurements.join()
                    satellites.join()
                }
            }
            val wifi = async { captureWifi(context) }
            val bluetooth = async { captureBluetooth(context) }
            val cells = async { cellular.cells() }
            val carriers = async { cellular.carriers() }

            val wifiReading = wifi.await()
            val gpsReading = gps.await()
            val satelliteReading = satellites.await()
            val gnssReading = measurements.await()
            val bluetoothReading = bluetooth.await()
            val cellReading = cells.await()
            val carrierReading = carriers.await()
            EnvironmentSnapshot(
                startedAtMillis = started,
                finishedAtMillis = System.currentTimeMillis(),
                wifi = wifiReading,
                gps = gpsReading,
                satellites = satelliteReading,
                gnssMeasurements = gnssReading,
                bluetooth = bluetoothReading,
                cells = cellReading,
                carriers = carrierReading,
            )
        }
    }
}
