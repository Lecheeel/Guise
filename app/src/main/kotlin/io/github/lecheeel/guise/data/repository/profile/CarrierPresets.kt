package io.github.lecheeel.guise.data.repository.profile

import io.github.lecheeel.guise.hook.profile.HookProfiles

internal data class CarrierPreset(
    val country: String,
    val plmn: String,
    val simName: String,
    val networkName: String = simName,
) {
    fun applyTo(profile: HookProfiles): HookProfiles = profile.copy(
        simPresent = true,
        simCountryIso = country,
        simOperator = plmn,
        simOperatorName = simName,
        networkCountryIso = country,
        networkOperator = plmn,
        networkOperatorName = networkName,
    )
}

// Source: Portal's CarrierPresetCatalog. Store PLMNs as strings to preserve the MNC width.
internal val carrierPresets = listOf(
    CarrierPreset("cn", "46000", "中国移动", "China Mobile"),
    CarrierPreset("cn", "46001", "中国联通", "China Unicom"),
    CarrierPreset("cn", "46003", "中国电信", "China Telecom"),
    CarrierPreset("cn", "46011", "中国电信", "China Telecom"),
    CarrierPreset("hk", "45400", "CSL"),
    CarrierPreset("hk", "45401", "中国移动香港", "CMHK"),
    CarrierPreset("hk", "45403", "3香港", "3HK"),
    CarrierPreset("hk", "45406", "SmarTone"),
    CarrierPreset("mo", "45500", "澳门电讯", "CTM"),
    CarrierPreset("mo", "45503", "3澳门", "3 Macau"),
    CarrierPreset("tw", "46692", "中华电信", "Chunghwa Telecom"),
    CarrierPreset("tw", "46697", "台湾大哥大", "Taiwan Mobile"),
    CarrierPreset("tw", "46699", "远传电信", "FarEasTone"),
    CarrierPreset("jp", "44010", "NTT docomo"),
    CarrierPreset("jp", "44020", "au", "au by KDDI"),
    CarrierPreset("jp", "44050", "SoftBank"),
    CarrierPreset("kr", "45005", "SK Telecom"),
    CarrierPreset("kr", "45008", "KT", "KT Corporation"),
    CarrierPreset("kr", "45006", "LG U+"),
    CarrierPreset("us", "310260", "T-Mobile", "T-Mobile USA"),
    CarrierPreset("us", "310410", "AT&T"),
    CarrierPreset("us", "311480", "Verizon"),
    CarrierPreset("gb", "23415", "Vodafone UK"),
    CarrierPreset("gb", "23430", "EE"),
    CarrierPreset("gb", "23410", "O2 UK"),
    CarrierPreset("gb", "23420", "Three UK"),
    CarrierPreset("de", "26201", "Telekom", "T-Mobile DE"),
    CarrierPreset("fr", "20801", "Orange FR"),
    CarrierPreset("au", "50501", "Telstra"),
    CarrierPreset("ca", "302220", "Telus", "Telus Mobility"),
    CarrierPreset("in", "40411", "Airtel", "Bharti Airtel"),
    CarrierPreset("br", "72406", "Vivo"),
)
