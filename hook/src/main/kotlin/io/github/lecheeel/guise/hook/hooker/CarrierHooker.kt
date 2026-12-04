package io.github.lecheeel.guise.hook.hooker

import android.os.PersistableBundle
import android.telephony.TelephonyManager
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.Locale

internal class CarrierHooker(private val runtime: HookRuntime, private val profile: HookProfiles) {
    fun install() {
        val telephony = "android.telephony.TelephonyManager"
        val absent = profile.simPresent == false
        val simNumeric = if (absent) "" else profile.simOperator
        val simName = if (absent) "" else profile.simOperatorName
        val simCountry = if (absent) "" else profile.simCountryIso?.lowercase(Locale.ROOT)
        val networkNumeric = profile.networkOperator ?: profile.simOperator
        val networkCountry = profile.networkCountryIso?.lowercase(Locale.ROOT)

        fun override(type: String, value: Any?, vararg names: String) {
            if (value != null) runtime.after(type, *names) { _, _ -> value }
        }

        override(telephony, simNumeric, "getSimOperator", "getSimOperatorNumeric", "getSimOperatorNumericForPhone")
        override(telephony, simName, "getSimOperatorName", "getSimOperatorNameForPhone")
        override(telephony, simCountry, "getSimCountryIso", "getSimCountryIsoForPhone")
        override(telephony, networkNumeric, "getNetworkOperator", "getNetworkOperatorForPhone")
        override(telephony, profile.networkOperatorName, "getNetworkOperatorName")
        override(telephony, networkCountry, "getNetworkCountryIso", "getNetworkCountryIsoForPhone")
        profile.simPresent?.let { present ->
            val state = if (present) TelephonyManager.SIM_STATE_READY else TelephonyManager.SIM_STATE_ABSENT
            override(telephony, state, "getSimState")
            override(telephony, present, "hasIccCard")
        }

        val subscription = "android.telephony.SubscriptionInfo"
        override(subscription, simName, "getCarrierName")
        override(subscription, simCountry, "getCountryIso")
        simNumeric?.takeIf { it.isEmpty() || it.length in 5..6 && it.all { digit -> digit in '0'..'9' } }?.let {
            val mcc = it.take(3)
            val mnc = it.drop(3)
            runtime.after(subscription, "getMccString") { _, _ -> mcc.ifEmpty { null } }
            runtime.after(subscription, "getMncString") { _, _ -> mnc.ifEmpty { null } }
            override(subscription, mcc.toIntOrNull() ?: 0, "getMcc")
            override(subscription, mnc.toIntOrNull() ?: 0, "getMnc")
        }
        if (!absent && (simCountry != null || simName != null)) {
            installCarrierConfig(simCountry, simName)
        }
        if (!absent) {
            profile.simPhoneNumber?.takeIf { it.isNotBlank() }?.let { CarrierNumberHooker(runtime, it).install() }
        }
    }

    private fun installCarrierConfig(country: String?, name: String?) {
        // Use the same app-visible carrier overrides as Nrfr, while retaining permission redaction.
        runtime.after("android.telephony.CarrierConfigManager", "getConfig", "getConfigForSubId") { result, chain ->
            val original = result as? PersistableBundle ?: return@after result
            if (original.isEmpty) return@after original
            val requested = chain.args.firstOrNull { it is Array<*> } as? Array<*>
            fun includes(key: String) = requested == null || key in requested
            PersistableBundle(original).apply {
                if (country != null && includes("sim_country_iso_override_string")) {
                    putString("sim_country_iso_override_string", country)
                }
                if (name != null) {
                    if (includes("carrier_name_override_bool")) putBoolean("carrier_name_override_bool", true)
                    if (includes("carrier_name_string")) putString("carrier_name_string", name)
                }
            }
        }
    }
}
