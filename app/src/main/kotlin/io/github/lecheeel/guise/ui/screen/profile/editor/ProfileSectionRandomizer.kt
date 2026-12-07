package io.github.lecheeel.guise.ui.screen.profile.editor

import android.content.res.AssetManager
import android.icu.util.TimeZone
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.annotation.StringRes
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.AdvertisingIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.AndroidIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.CarrierCatalog
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.IccidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImeiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MacAddressRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MeidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.SerialNumberRandomRepo
import io.github.lecheeel.guise.data.repository.profile.WiFiNameRandomRepo
import io.github.lecheeel.guise.data.repository.profile.imsiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.loadCarrierNumberOptions
import io.github.lecheeel.guise.data.repository.profile.profileRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import kotlin.random.Random

internal suspend fun randomProfileSection(
    @StringRes title: Int,
    assets: AssetManager,
    catalog: DeviceCatalog,
    simOperator: String?,
    random: Random = profileRandom,
): Profiles = when (title) {
    R.string.system_properties -> {
        val device = catalog.pick(brand = null, query = "") ?: throw IOException("Device catalog is empty")
        Profiles(properties = device.identity())
    }
    R.string.network_info, R.string.device_profile_wifi -> Profiles(
        networkType = networkTransports.random(random),
        mobileNetType = mobileTypes.random(random),
        wifiSsid = WiFiNameRandomRepo.generate().value,
        wifiBssid = MacAddressRandomRepo.generate().value,
        wifiMac = MacAddressRandomRepo.generate().value,
    )
    R.string.profile_carrier_title -> withContext(Dispatchers.IO) {
        val presets = CarrierCatalog.load(assets).presets
        presets.shuffled(random).firstNotNullOfOrNull { carrier ->
            val options = loadCarrierNumberOptions(assets, carrier.country, carrier.plmn)
            options.generate(options.cities.keys.randomOrNull(random), random)?.let { number ->
                carrier.applyTo(Profiles.Empty).copy(simPhoneNumber = number, mobileNetType = mobileTypes.random(random))
            }
        } ?: throw IOException("No carrier with usable number data")
    }
    R.string.location -> Profiles(
        latitude = random.nextDouble(-90.0, 90.0),
        longitude = random.nextDouble(-180.0, 180.0),
    )
    R.string.base_station -> Profiles(
        cid = random.nextLong(1, 65_535),
        lac = random.nextInt(1, 65_534),
        pci = random.nextInt(504),
    )
    R.string.app_info -> {
        val major = random.nextInt(1, 21)
        val minor = random.nextInt(100)
        val patch = random.nextInt(100)
        Profiles(versionName = "$major.$minor.$patch", versionCode = major * 10_000L + minor * 100L + patch)
    }
    R.string.resource_configuration -> {
        val (locale, timezone) = resourceLocales.shuffled(random).firstNotNullOf { locale ->
            TimeZone.getAvailableIDs(locale.country).randomOrNull(random)?.let { locale to it }
        }
        Profiles(
            language = locale.toString(),
            timezone = timezone,
            densityDpi = densities.random(random),
            fontScale = fontScales.random(random),
            nightMode = random.nextBoolean(),
        )
    }
    R.string.identity, R.string.device_profile_identifiers -> Profiles(
        imei = ImeiRandomRepo.generate().value,
        meid = MeidRandomRepo.generate().value,
        imsi = imsiRandomRepo(simOperator).generate().value,
        iccid = IccidRandomRepo.generate().value,
        ssaid = AndroidIdRandomRepo.generate().value,
        gaid = AdvertisingIdRandomRepo.generate().value,
        oaid = AdvertisingIdRandomRepo.generate().value,
        msaAaid = AdvertisingIdRandomRepo.generate().value,
        serialNumber = SerialNumberRandomRepo.generate().value,
        bluetoothMac = MacAddressRandomRepo.generate().value,
    )
    R.string.profile_privacy -> Profiles(
        allowScreenshots = random.nextBoolean(),
        hideContactQueries = random.nextBoolean(),
        hideImageQueries = random.nextBoolean(),
        hideVideoQueries = random.nextBoolean(),
        hideAudioQueries = random.nextBoolean(),
    )
    R.string.profile_battery -> Profiles(batteryLevel = random.nextInt(101))
    else -> error("Missing random profile values for section $title")
}

internal fun ProfileEditorSection.applyRandomValues(draft: Profiles, generated: Profiles): Profiles {
    if (header.title == R.string.system_properties) return draft.replaceDeviceIdentity(generated.properties)

    val base = when (header.title) {
        R.string.network_info, R.string.device_profile_wifi -> draft.copy(disableWifiLocation = false)
        R.string.base_station -> draft.copy(disableCellLocation = false)
        else -> draft
    }
    val applied = entries.filterIsInstance<ProfileReviseEditor.Editor<*>>().applyTemplate(base, generated)
    return if (header.title == R.string.profile_carrier_title) applied.alignImsiWithOperator() else applied
}

internal fun Profiles.alignImsiWithOperator(): Profiles {
    val operator = simOperator ?: return this
    val existing = imsi ?: return this
    return if (existing.startsWith(operator)) this else copy(imsi = imsiRandomRepo(operator).generate().value)
}

private val networkTransports = listOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR)
private val mobileTypes = listOf(
    TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_LTE, TelephonyManager.NETWORK_TYPE_NR,
)
private val resourceLocales by lazy { Locale.getAvailableLocales().filter { it.country.isNotEmpty() && it.language.isNotEmpty() } }
private val densities = listOf(240, 320, 400, 440, 480, 560)
private val fontScales = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f)
