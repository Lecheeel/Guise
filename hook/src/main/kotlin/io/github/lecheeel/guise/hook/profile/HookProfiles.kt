package io.github.lecheeel.guise.hook.profile

import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json


@Serializable
data class HookProfiles(
    @Transient
    val packageName: String? = null,
    val properties: PropertiesProfile = PropertiesProfile.Empty,

    // Package Info
    val versionName: String? = null,
    val versionCode: Long? = null,

    // Resource Configuration
    val language: String? = null,
    val densityDpi: Int? = null,
    val fontScale: Float? = null,
    val nightMode: Boolean? = null,

    // Network
    val networkType: Int? = null,
    val mobileNetType: Int? = null,
    val simOperator: String? = null,

    val wifiSsid: String? = null,
    val wifiBssid: String? = null,
    val wifiMac: String? = null,

    // Base station
    val cid: Long? = null,
    val lac: Int? = null,
    val pci: Int? = null,

    // Location
    /** 经度 */
    val longitude: Double? = null,
    /** 维度 */
    val latitude: Double? = null,
    /** 返回空的WiFi信息  */
    val disableWifiLocation: Boolean = false,
    /** 返回空的基站信息 */
    val disableCellLocation: Boolean = false,

    val imei: String? = null,
    val meid: String? = null,
    val imsi: String? = null,
    val iccid: String? = null,
    val ssaid: String? = null,
    val gaid: String? = null,
    val oaid: String? = null,
    val msaAaid: String? = null,
    val serialNumber: String? = null,
    val bluetoothMac: String? = null,

    val timezone: String? = null,
    val simOperatorName: String? = null,
    val simCountryIso: String? = null,
    val simPresent: Boolean? = null,
    val networkOperator: String? = null,
    val networkOperatorName: String? = null,
    val networkCountryIso: String? = null,
    val simPhoneNumber: String? = null,
    val batteryLevel: Int? = null,
    val allowScreenshots: Boolean? = null,
    val hideContactQueries: Boolean? = null,
    val hideImageQueries: Boolean? = null,
    val hideVideoQueries: Boolean? = null,
    val hideAudioQueries: Boolean? = null,
) : Profile {

    val mcc = simOperator?.takeIf { it.length >= 5 }?.take(3)
    val mnc = simOperator?.takeIf { it.length >= 5 }?.drop(3)
    val tac = lac

    val isLocationAvailable get() = latitude != null || longitude != null
    internal val reportedBatteryLevel get() = batteryLevel?.takeIf { it in 0..100 }
    internal val hidesPersonalQueries get() = hideContactQueries == true || hideImageQueries == true ||
        hideVideoQueries == true || hideAudioQueries == true
    internal val hasAdvertisingIdentifiers get() = !gaid.isNullOrBlank() || !oaid.isNullOrBlank() || !msaAaid.isNullOrBlank()
    internal val hasTelephonyIdentifiers get() = !imei.isNullOrBlank() || !meid.isNullOrBlank() ||
        !imsi.isNullOrBlank() || !iccid.isNullOrBlank()
    internal val hasIdentifierOverrides get() = hasAdvertisingIdentifiers || hasTelephonyIdentifiers ||
        !ssaid.isNullOrBlank() || !serialNumber.isNullOrBlank() || wifiMac != null || !bluetoothMac.isNullOrBlank()

    override val isAvailable: Boolean
        get() = this != if (packageName == null) Empty else Empty.copy(packageName = packageName)

    fun toJsonStr(): String {
        return Json.encodeToString(serializer(), this)
    }

    companion object {
        @JvmStatic
        val Empty = HookProfiles()

        fun fromJsonStr(json: String): HookProfiles {
            return runCatching { Json.decodeFromString(serializer(), json) }.getOrDefault(Empty)
        }

    }
}
