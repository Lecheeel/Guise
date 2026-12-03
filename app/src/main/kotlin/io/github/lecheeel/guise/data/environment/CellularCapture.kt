package io.github.lecheeel.guise.data.environment

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoTdscdma
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal class CellularCapture(private val context: Context) {
    suspend fun carriers(): EnvironmentReading<List<CarrierObservation>> = captureReading {
        if (!context.hasPermission(Manifest.permission.READ_PHONE_STATE)) {
            return@captureReading EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED)
        }
        val radios = radios()
        if (radios.isEmpty()) return@captureReading EnvironmentReading(ReadingStatus.UNSUPPORTED)
        val observations = radios.map { (id, slot, manager) ->
            CarrierObservation(
                id, slot,
                publicValue { manager.simOperator },
                publicValue { manager.simOperatorName },
                publicValue { manager.simCountryIso },
                publicValue { manager.simState },
                publicValue { manager.networkOperator },
                publicValue { manager.networkOperatorName },
                publicValue { manager.networkCountryIso },
                publicValue { manager.dataNetworkType },
                publicValue { manager.voiceNetworkType },
                publicValue { manager.isNetworkRoaming },
            )
        }
        EnvironmentReading(ReadingStatus.CAPTURED, observations)
    }

    suspend fun cells(): EnvironmentReading<List<CellObservation>> = captureReading {
        if (!context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            return@captureReading EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED)
        }
        val location = context.getSystemService(LocationManager::class.java)
        if (location != null && !LocationManagerCompat.isLocationEnabled(location)) {
            return@captureReading EnvironmentReading(ReadingStatus.DISABLED)
        }
        val radios = radios()
        if (radios.isEmpty()) return@captureReading EnvironmentReading(ReadingStatus.UNSUPPORTED)
        val readings = coroutineScope {
            radios.map { radio ->
                async {
                    val fresh = if (Build.VERSION.SDK_INT >= 29) requestUpdate(radio.manager) else null
                    val cells = fresh?.takeIf { it.isNotEmpty() } ?: radio.manager.allCellInfo.orEmpty()
                    val cached = fresh.isNullOrEmpty()
                    cells.mapNotNull { cell -> cell.observation(radio.id, cached) }
                }
            }.awaitAll().flatten()
        }.sortedWith(compareByDescending<CellObservation> { it.registered }.thenByDescending { it.signalDbm })
            .distinctBy {
                listOf(it.subscriptionId, it.radio, it.mcc, it.mnc, it.cellId, it.areaCode, it.physicalId, it.channel, it.systemId)
            }.take(128)

        when {
            readings.isEmpty() -> EnvironmentReading(ReadingStatus.EMPTY)
            readings.all { it.cached } -> EnvironmentReading(ReadingStatus.CACHED, readings)
            else -> EnvironmentReading(ReadingStatus.CAPTURED, readings)
        }
    }

    private fun radios(): List<Radio> {
        val manager = context.getSystemService(TelephonyManager::class.java) ?: return emptyList()
        val subscriptions = if (context.hasPermission(Manifest.permission.READ_PHONE_STATE)) {
            publicValue { context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList }
        } else null
        return subscriptions.orEmpty().take(8).map { subscription ->
            Radio(subscription.subscriptionId, subscription.simSlotIndex, manager.createForSubscriptionId(subscription.subscriptionId))
        }.ifEmpty { listOf(Radio(null, null, manager)) }
    }

    @RequiresApi(29)
    private suspend fun requestUpdate(manager: TelephonyManager): List<CellInfo>? {
        val updated = CompletableDeferred<List<CellInfo>?>()
        manager.requestCellInfoUpdate(ContextCompat.getMainExecutor(context), object : TelephonyManager.CellInfoCallback() {
            override fun onCellInfo(cellInfo: MutableList<CellInfo>) { updated.complete(cellInfo) }
            override fun onError(errorCode: Int, detail: Throwable?) { updated.complete(null) }
        })
        return withTimeoutOrNull(5_000L) { updated.await() }
    }

    private fun CellInfo.observation(subscription: Int?, cached: Boolean): CellObservation? {
        val (cell, signal) = when {
            Build.VERSION.SDK_INT >= 29 && this is CellInfoNr -> {
                val id = cellIdentity as android.telephony.CellIdentityNr
                Identity("NR", id.mccString, id.mncString, id.nci.available(), id.tac, id.pci, id.nrarfcn,
                    if (Build.VERSION.SDK_INT >= 30) id.bands.toList() else emptyList()) to cellSignalStrength
            }
            this is CellInfoLte -> cellIdentity.let { id ->
                Identity("LTE", if (Build.VERSION.SDK_INT >= 28) id.mccString else legacyCode(id.mcc, 3),
                    if (Build.VERSION.SDK_INT >= 28) id.mncString else legacyCode(id.mnc, 2),
                    id.ci.available()?.toLong(), id.tac, id.pci, id.earfcn,
                    if (Build.VERSION.SDK_INT >= 30) id.bands.toList() else emptyList()) to cellSignalStrength
            }
            this is CellInfoGsm -> cellIdentity.let { id ->
                Identity("GSM", if (Build.VERSION.SDK_INT >= 28) id.mccString else legacyCode(id.mcc, 3),
                    if (Build.VERSION.SDK_INT >= 28) id.mncString else legacyCode(id.mnc, 2),
                    id.cid.available()?.toLong(), id.lac, id.bsic, id.arfcn) to cellSignalStrength
            }
            this is CellInfoWcdma -> cellIdentity.let { id ->
                Identity("WCDMA", if (Build.VERSION.SDK_INT >= 28) id.mccString else legacyCode(id.mcc, 3),
                    if (Build.VERSION.SDK_INT >= 28) id.mncString else legacyCode(id.mnc, 2),
                    id.cid.available()?.toLong(), id.lac, id.psc, id.uarfcn) to cellSignalStrength
            }
            Build.VERSION.SDK_INT >= 29 && this is CellInfoTdscdma -> cellIdentity.let { id ->
                Identity("TD-SCDMA", id.mccString, id.mncString, id.cid.available()?.toLong(),
                    id.lac, id.cpid, id.uarfcn) to cellSignalStrength
            }
            this is CellInfoCdma -> cellIdentity.let { id ->
                Identity("CDMA", id = id.basestationId.available()?.toLong(), area = id.networkId,
                    systemId = id.systemId) to cellSignalStrength
            }
            else -> return null
        }
        return cell.observation(this, signal, subscription, cached)
    }

    private data class Identity(
        val radio: String,
        val mcc: String? = null,
        val mnc: String? = null,
        val id: Long?,
        val area: Int?,
        val physical: Int? = null,
        val channel: Int? = null,
        val bands: List<Int> = emptyList(),
        val systemId: Int? = null,
    ) {
        fun observation(source: CellInfo, strength: CellSignalStrength, subscription: Int?, cached: Boolean) =
            CellObservation(
                radio, subscription, source.isRegistered, mcc, mnc, id, area?.available(),
                physical?.available(), channel?.available(), bands, strength.dbm.available(), strength.level,
                source.timeStamp, cached, systemId?.available(),
            )
    }

    private data class Radio(val id: Int?, val slot: Int?, val manager: TelephonyManager)
}

private fun Int.available() = takeUnless { it == Int.MAX_VALUE }
private fun Long.available() = takeUnless { it == Long.MAX_VALUE }
private fun legacyCode(code: Int, digits: Int) = code.available()?.toString()?.padStart(digits, '0')

private inline fun <T> publicValue(get: () -> T): T? = try {
    get()
} catch (_: SecurityException) {
    null
} catch (_: UnsupportedOperationException) {
    null
}
