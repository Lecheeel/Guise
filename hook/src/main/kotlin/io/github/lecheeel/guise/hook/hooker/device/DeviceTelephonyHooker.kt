package io.github.lecheeel.guise.hook.hooker.device

import android.Manifest.permission.READ_PHONE_NUMBERS
import android.Manifest.permission.READ_PHONE_STATE
import android.Manifest.permission.READ_SMS
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Binder
import android.os.Build
import android.os.PersistableBundle
import android.os.Process
import android.provider.Telephony
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import io.github.lecheeel.guise.hook.profile.telephonyIdentifierFor
import io.github.lecheeel.guise.hook.profile.telephonyIdentifierMethods
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.Locale

/** Overlays app-facing telephony service responses after Android has run its permission checks. */
internal class DeviceTelephonyHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
    modulePackage: String,
) {
    @Volatile
    private var context: Context? = null
    private val properties = DeviceCarrierProperties(runtime, modulePackage)

    fun install() {
        runtime.debug("Installing device telephony hooks")
        context = runtime.currentApplication()
        runtime.after("android.app.Application", "attach") { result, chain ->
            (chain.thisObject as? Context)?.takeIf { it.packageName == runtime.packageName }?.let {
                context = it
                source.refreshSoon()
                runtime.debug("Phone application context attached")
            }
            result
        }

        val phone = "com.android.phone.PhoneInterfaceManager"
        installNumber(phone, true, "getLine1NumberForDisplay")
        installNumber("com.android.internal.telephony.PhoneSubInfoController", true,
            "getLine1Number", "getLine1NumberForSubscriber")
        installDeviceIdentifiers()
        for (host in listOf("com.android.internal.telephony.SubscriptionController",
            "com.android.internal.telephony.subscription.SubscriptionManagerService")) {
            installNumber(host, false, "getPhoneNumber", "getPhoneNumberFromFirstAvailableSource")
            if (runtime.findClass(host) != null) {
                runCatching { installSubscriptions(host) }
                    .onFailure { runtime.warn("Subscription overlay unavailable for $host", it) }
            }
        }

        runtime.after(phone, "getNetworkCountryIsoForPhone") { original, chain ->
            val country = source.profile.networkCountryIso ?: return@after original
            val slot = chain.args.firstOrNull()
            if (externalCaller() && (slot == 0 || slot == -1)) country.lowercase(Locale.ROOT) else original
        }
        runtime.after(phone, "getNetworkTypeForSubscriber", "getDataNetworkTypeForSubscriber") { original, _ ->
            val network = source.profile.mobileNetType ?: return@after original
            if (externalCaller()) network else original
        }
        runtime.after("com.android.phone.CarrierConfigLoader", "getConfigForSubId",
            "getConfigForSubIdWithFeature", "getConfigSubsetForSubIdWithFeature") { original, chain ->
            val profile = source.profile
            val bundle = original as? PersistableBundle ?: return@after original
            if (!externalCaller() || bundle.isEmpty || profile.simCountryIso == null && profile.simOperatorName == null) {
                return@after original
            }
            val requested = chain.args.firstOrNull { it is Array<*> } as? Array<*>
            PersistableBundle(bundle).apply {
                if (requested == null || "sim_country_iso_override_string" in requested) {
                    profile.simCountryIso?.let { putString("sim_country_iso_override_string", it.lowercase(Locale.ROOT)) }
                }
                profile.simOperatorName?.let { name ->
                    if (requested == null || "carrier_name_override_bool" in requested) putBoolean("carrier_name_override_bool", true)
                    if (requested == null || "carrier_name_string" in requested) putString("carrier_name_string", name)
                }
            }
        }
        source.start { profile -> context?.let { properties.reconcile(it, profile) } ?: true }
    }

    private fun installNumber(host: String, legacy: Boolean, vararg names: String) {
        runtime.after(host, *names) { original, chain ->
            val number = source.profile.simPhoneNumber?.takeUnless { it.isBlank() } ?: return@after original
            if (!externalCaller()) return@after original
            val explicitSource = chain.args.getOrNull(1) as? Int
            if (!legacy && explicitSource != null && explicitSource != SubscriptionManager.PHONE_NUMBER_SOURCE_UICC) {
                return@after original
            }
            if (original is String && original.isNotEmpty() || canReadNumber(chain.args, legacy)) number else original
        }
    }

    private fun installDeviceIdentifiers() {
        for (host in listOf(
            "com.android.internal.telephony.PhoneSubInfoController",
            "com.android.phone.PhoneInterfaceManager",
        )) {
            runtime.after(host, *telephonyIdentifierMethods) { original, chain ->
                if (!externalCaller() || original !is String || original.isBlank()) return@after original
                source.profile.telephonyIdentifierFor(chain.executable.name, original) ?: original
            }
        }
    }

    private fun installSubscriptions(host: String) {
        val builder = runtime.findClass("android.telephony.SubscriptionInfo\$Builder") ?: return
        val copy = builder.getConstructor(SubscriptionInfo::class.java)
        val carrier = builder.getMethod("setCarrierName", CharSequence::class.java)
        val country = builder.getMethod("setCountryIso", String::class.java)
        val mcc = builder.getMethod("setMcc", String::class.java)
        val mnc = builder.getMethod("setMnc", String::class.java)
        val number = builder.getMethod("setNumber", String::class.java)
        val setIccId = builder.declaredMethods.firstOrNull {
            it.name == "setIccId" && it.parameterTypes.contentEquals(arrayOf(String::class.java))
        }?.apply { isAccessible = true }
        val getIccId = SubscriptionInfo::class.java.declaredMethods.firstOrNull {
            it.name == "getIccId" && it.parameterTypes.isEmpty()
        }?.apply { isAccessible = true }
        val build = builder.getMethod("build")
        runtime.after(host, "getActiveSubscriptionInfo", "getActiveSubscriptionInfoForSimSlotIndex",
            "getActiveSubscriptionInfoList", "getCompleteActiveSubscriptionInfoList", "getAllSubInfoList") { original, chain ->
            val profile = source.profile
            val configuredNumber = profile.simPhoneNumber?.takeUnless(String::isBlank)
            val configuredIccId = profile.iccid?.takeIf { IdentifierFormats.isIccid(it) }
            val overlaysCarrier = profile.simOperatorName != null || profile.simCountryIso != null || profile.mcc != null
            if ((!overlaysCarrier && configuredNumber == null && configuredIccId == null) || !externalCaller()) {
                return@after original
            }
            fun update(info: SubscriptionInfo): SubscriptionInfo {
                @Suppress("DEPRECATION")
                val allowedNumber = configuredNumber?.takeIf {
                    info.simSlotIndex == 0 && (info.number.isNotEmpty() || canReadNumber(chain.args, true))
                }
                val allowedIccId = configuredIccId?.takeIf {
                    setIccId != null && !(getIccId?.invoke(info) as? String).isNullOrBlank()
                }
                val overlaysThisCarrier = overlaysCarrier && info.simSlotIndex == 0
                if (!overlaysThisCarrier && allowedNumber == null && allowedIccId == null) return info
                val result = copy.newInstance(info)
                if (overlaysThisCarrier) {
                    profile.simOperatorName?.let { carrier.invoke(result, it) }
                    profile.simCountryIso?.let { country.invoke(result, it.lowercase(Locale.ROOT)) }
                    profile.mcc?.let { mcc.invoke(result, it) }
                    profile.mnc?.let { mnc.invoke(result, it) }
                }
                allowedNumber?.let { number.invoke(result, it) }
                allowedIccId?.let { setIccId?.invoke(result, it) }
                return build.invoke(result) as SubscriptionInfo
            }
            when (original) {
                is SubscriptionInfo -> update(original)
                is List<*> -> original.map { if (it is SubscriptionInfo) update(it) else it }
                else -> original
            }
        }
    }

    private fun externalCaller(): Boolean = Binder.getCallingUid() != Process.myUid()

    @Suppress("DEPRECATION")
    private fun canReadNumber(arguments: List<Any?>, legacy: Boolean): Boolean {
        val app = context ?: return false
        val uid = Binder.getCallingUid()
        val pid = Binder.getCallingPid()
        val ops = app.getSystemService(AppOpsManager::class.java) ?: return false
        val name = arguments.filterIsInstance<String>().firstOrNull()
            ?: app.packageManager.getPackagesForUid(uid)?.singleOrNull() ?: return false
        if (runCatching { ops.checkPackage(uid, name) }.isFailure) return false
        fun allowed(permission: String, operation: String): Boolean =
            app.checkPermission(permission, pid, uid) == PERMISSION_GRANTED &&
                ops.checkOpNoThrow(operation, uid, name) == AppOpsManager.MODE_ALLOWED
        if (app.checkPermission("android.permission.READ_PRIVILEGED_PHONE_STATE", pid, uid) == PERMISSION_GRANTED ||
            allowed(READ_PHONE_NUMBERS, AppOpsManager.OPSTR_READ_PHONE_NUMBERS)
        ) return true
        if (!legacy) return false
        if (allowed(READ_SMS, AppOpsManager.OPSTR_READ_SMS)) return true
        val target = runCatching { app.packageManager.getApplicationInfo(name, 0).targetSdkVersion }.getOrNull()
        if ((Build.VERSION.SDK_INT < 30 || target != null && target <= 29) &&
            allowed(READ_PHONE_STATE, AppOpsManager.OPSTR_READ_PHONE_STATE)
        ) return true
        return ops.checkOpNoThrow("android:write_sms", uid, name) == AppOpsManager.MODE_ALLOWED &&
            Telephony.Sms.getDefaultSmsPackage(app) == name
    }
}
