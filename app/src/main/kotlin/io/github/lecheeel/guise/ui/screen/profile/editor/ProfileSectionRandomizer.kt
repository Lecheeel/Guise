package io.github.lecheeel.guise.ui.screen.profile.editor

import android.content.res.AssetManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.annotation.StringRes
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.AdvertisingIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.AndroidIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.IccidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImeiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImsiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MacAddressRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MeidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.SerialNumberRandomRepo
import io.github.lecheeel.guise.data.repository.profile.WiFiNameRandomRepo
import io.github.lecheeel.guise.data.repository.profile.carrierPresets
import io.github.lecheeel.guise.data.repository.profile.loadCarrierNumberOptions
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.random.Random

internal suspend fun randomProfileSection(
    @StringRes title: Int,
    assets: AssetManager,
    random: Random = Random.Default,
): Profiles = when (title) {
    R.string.system_properties -> Profiles(properties = randomBuild(random))
    R.string.network_info, R.string.device_profile_wifi -> Profiles(
        networkType = networkTransports.random(random),
        mobileNetType = mobileTypes.random(random),
        wifiSsid = WiFiNameRandomRepo.generate().value,
        wifiBssid = MacAddressRandomRepo.generate().value,
        wifiMac = MacAddressRandomRepo.generate().value,
        disableWifiLocation = random.nextBoolean(),
    )
    R.string.profile_carrier_title -> withContext(Dispatchers.IO) {
        val carrier = carrierPresets.random(random)
        val options = loadCarrierNumberOptions(assets, carrier.country, carrier.plmn)
        val number = options.generate(options.cities.keys.randomOrNull(random), random)
            ?: throw IOException("No number available for ${carrier.plmn}")
        carrier.applyTo(Profiles.Empty).copy(simPhoneNumber = number, mobileNetType = mobileTypes.random(random))
    }
    R.string.location -> Profiles(
        latitude = random.nextDouble(-90.0, 90.0),
        longitude = random.nextDouble(-180.0, 180.0),
        disableWifiLocation = random.nextBoolean(),
        disableCellLocation = random.nextBoolean(),
    )
    R.string.base_station -> Profiles(
        cid = random.nextLong(1, 1L shl 28),
        lac = random.nextInt(1, 65_534),
        pci = random.nextInt(504),
        disableCellLocation = random.nextBoolean(),
    )
    R.string.app_info -> {
        val major = random.nextInt(1, 21)
        val minor = random.nextInt(100)
        val patch = random.nextInt(100)
        Profiles(versionName = "$major.$minor.$patch", versionCode = major * 10_000L + minor * 100L + patch)
    }
    R.string.resource_configuration -> {
        val (language, timezone) = resourceLocales.random(random)
        Profiles(
            language = language,
            timezone = timezone,
            densityDpi = densities.random(random),
            fontScale = fontScales.random(random),
            nightMode = random.nextBoolean(),
        )
    }
    R.string.identity, R.string.device_profile_identifiers -> Profiles(
        imei = ImeiRandomRepo.generate().value,
        meid = MeidRandomRepo.generate().value,
        imsi = ImsiRandomRepo.generate().value,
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
    val values = if (header.title == R.string.system_properties) {
        generated.copy(properties = generated.properties.copy(
            customProperties = draft.properties.customProperties + generated.properties.customProperties,
        ))
    } else generated
    return entries.filterIsInstance<ProfileReviseEditor.Editor<*>>().fold(draft) { profile, field ->
        val clear = (field === hideWifiLocationEditor && !values.disableWifiLocation) ||
            (field === hideCellLocationEditor && !values.disableCellLocation)
        if (clear) field.onValueClear(profile) else field.applyTemplate(profile, values)
    }
}

private val networkTransports = listOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR)
private val mobileTypes = listOf(
    TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_LTE, TelephonyManager.NETWORK_TYPE_NR,
)
private val resourceLocales = listOf(
    "zh_CN" to "Asia/Shanghai",
    "ja_JP" to "Asia/Tokyo",
    "en_US" to "America/New_York",
    "en_GB" to "Europe/London",
    "de_DE" to "Europe/Berlin",
)
private val densities = listOf(240, 320, 400, 440, 480, 560)
private val fontScales = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f)

private val androidBuilds = listOf(
    "12" to "SP1A.210812.016",
    "13" to "TP1A.220905.004",
    "14" to "UP1A.231005.007",
    "15" to "AP3A.241005.015",
    "16" to "BP2A.250605.031",
)

private fun randomBuild(random: Random): PropertiesProfile {
    val (release, buildId) = androidBuilds.random(random)
    val tablet = random.nextBoolean()
    val kind = if (tablet) "tablet" else "phone"
    val generation = random.nextInt(1, 10)
    val device = "guise_${kind}_$generation"
    val incremental = random.nextInt(1_000_000, 10_000_000).toString()
    val type = "userdebug"
    val tags = "test-keys"
    return PropertiesProfile(
        brand = "Guise",
        manufacturer = "Guise",
        model = "Guise ${kind.replaceFirstChar(Char::uppercaseChar)} $generation",
        product = device,
        device = device,
        displayId = "$buildId $tags",
        fingerprint = "Guise/$device/$device:$release/$buildId/$incremental:$type/$tags",
        androidRelease = release,
        board = device,
        hardware = "ranchu",
        characteristics = if (tablet) "tablet" else "default",
        customProperties = mapOf(
            "ro.build.version.incremental" to incremental,
            "ro.build.type" to type,
            "ro.build.tags" to tags,
        ),
        buildId = buildId,
    )
}
