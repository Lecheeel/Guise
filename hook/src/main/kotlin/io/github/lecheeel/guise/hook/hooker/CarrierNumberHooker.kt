package io.github.lecheeel.guise.hook.hooker

import android.Manifest.permission.READ_PHONE_NUMBERS
import android.Manifest.permission.READ_PHONE_STATE
import android.Manifest.permission.READ_SMS
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import android.os.Process
import android.provider.Telephony
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import io.github.lecheeel.guise.hook.util.HookRuntime

internal class CarrierNumberHooker(private val runtime: HookRuntime, private val number: String) {
    @Volatile
    private var context: Context? = null

    fun install() {
        context = runtime.currentApplication()
        runtime.after("android.app.Application", "attach") { result, chain ->
            (chain.thisObject as? Context)?.takeIf { it.packageName == runtime.packageName }?.let { context = it }
            result
        }
        runtime.after("android.telephony.TelephonyManager", "getLine1Number") { original, chain ->
            val manager = chain.thisObject as? TelephonyManager
            val subscriptionId = chain.args.firstOrNull() as? Int
            if (permitted(legacy = true) { hasCarrierPrivileges(manager, subscriptionId) }) number else original
        }
        runtime.after("android.telephony.SubscriptionInfo", "getNumber") { original, chain ->
            val info = chain.thisObject as? SubscriptionInfo
            if (permitted(legacy = true) { hasCarrierPrivileges(subscriptionId = info?.subscriptionId) }) number else original
        }
        if (Build.VERSION.SDK_INT >= 33) {
            runtime.after("android.telephony.SubscriptionManager", "getPhoneNumber") { original, chain ->
                val subscriptionId = chain.args.firstOrNull() as? Int ?: return@after original
                val source = chain.args.getOrNull(1)
                if (subscriptionId < 0 || source != null && source != SubscriptionManager.PHONE_NUMBER_SOURCE_UICC) {
                    return@after original
                }
                if (permitted(legacy = false) { hasCarrierPrivileges(subscriptionId = subscriptionId) }) number else original
            }
        }
    }

    // Framework methods can return null or an empty string when an AppOp denies access.
    private inline fun permitted(legacy: Boolean, hasCarrierPrivileges: () -> Boolean): Boolean {
        val app = context ?: return false
        val ops = app.getSystemService(AppOpsManager::class.java) ?: return false
        if (app.checkSelfPermission("android.permission.READ_PRIVILEGED_PHONE_STATE") == PERMISSION_GRANTED ||
            allowed(app, ops, READ_PHONE_NUMBERS, AppOpsManager.OPSTR_READ_PHONE_NUMBERS)
        ) return true
        if (legacy) {
            if (allowed(app, ops, READ_SMS, AppOpsManager.OPSTR_READ_SMS)) return true
            val supportsPhoneState = Build.VERSION.SDK_INT < 30 || app.applicationInfo.targetSdkVersion <= 29
            if (supportsPhoneState && allowed(app, ops, READ_PHONE_STATE, AppOpsManager.OPSTR_READ_PHONE_STATE)) return true
            if (appOpAllowed(app, ops, "android:write_sms") && Telephony.Sms.getDefaultSmsPackage(app) == app.packageName) {
                return true
            }
        }
        return hasCarrierPrivileges()
    }

    private fun allowed(app: Context, ops: AppOpsManager, permission: String, operation: String): Boolean =
        app.checkSelfPermission(permission) == PERMISSION_GRANTED && appOpAllowed(app, ops, operation)

    @Suppress("DEPRECATION")
    private fun appOpAllowed(app: Context, ops: AppOpsManager, operation: String): Boolean {
        val packageName = if (Build.VERSION.SDK_INT >= 29) app.opPackageName else app.packageName
        return ops.checkOpNoThrow(operation, Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
    }

    private fun hasCarrierPrivileges(manager: TelephonyManager? = null, subscriptionId: Int?): Boolean {
        val telephony = manager ?: context?.getSystemService(TelephonyManager::class.java) ?: return false
        return if (subscriptionId == null || subscriptionId == Int.MAX_VALUE) telephony.hasCarrierPrivileges()
        else telephony.createForSubscriptionId(subscriptionId).hasCarrierPrivileges()
    }
}
