package io.github.lecheeel.guise.hook.hooker

import java.lang.reflect.Proxy
import java.util.Locale

internal enum class AdvertisingIdentifierKind {
    GAID, OAID, MSA_AAID,
}

internal object AdvertisingIdentifierTargets {
    private const val GOOGLE_PREFIX = "com.google.android.gms.ads.identifier."
    private const val HUAWEI_PREFIX = "com.huawei.hms.ads.identifier."
    private const val HEYTAP_PREFIX = "com.heytap.openid."
    private const val PLATFORM_AD_ID = "android.adservices.adid.AdId"
    private val advertisingIdMethods = setOf("GETID", "GETADVERTISINGID")
    private val oaidMethods = setOf("GETOAID", "GETOPENANONYMOUSID", "GETOPENANONYMOUSDEVICEID")
    private val heytapMethods = setOf("GETSERID", "GETOPENID")

    private val classPrefixes = listOf(
        GOOGLE_PREFIX,
        HUAWEI_PREFIX,
        "com.bun.",
        "com.android.id.impl.",
        "com.android.msasdk.",
        "com.vivo.identifier.",
        HEYTAP_PREFIX,
        "com.meizu.flyme.openidsdk.",
        "com.asus.msa.",
        "com.samsung.android.deviceidservice.",
        "com.zui.",
        "com.coolpad.deviceidsupport.",
    )

    val knownClasses = listOf(
        PLATFORM_AD_ID,
        "androidx.ads.identifier.AdvertisingIdInfo",
        "com.google.android.gms.ads.identifier.AdvertisingIdClient\$Info",
        "com.google.android.gms.ads.identifier.internal.IAdvertisingIdService\$Stub\$Proxy",
        "com.huawei.hms.ads.identifier.AdvertisingIdClient\$Info",
        "com.bun.supplier.IdSupplier",
        "com.bun.supplier.IdSupplierImpl",
        "com.bun.miitmdid.supplier.IdSupplier",
        "com.bun.miitmdid.provider.xiaomi.IdentifierManager",
        "com.bun.miitmdid.provider.nubia.NubiaIdentityImpl",
        "com.android.id.impl.IdProviderImpl",
        "com.vivo.identifier.IdentifierIdClient",
        "com.heytap.openid.sdk.OpenIDSDK",
        "com.meizu.flyme.openidsdk.OpenIdHelper",
        "com.asus.msa.sdid.SupplementaryDID",
        "com.samsung.android.deviceidservice.DeviceIdService",
        "com.zui.deviceidservice.DeviceidService",
        "com.coolpad.deviceidsupport.DeviceIdManager",
    )

    fun isSdkClass(name: String): Boolean = name == PLATFORM_AD_ID ||
        name == "androidx.ads.identifier.AdvertisingIdInfo" || classPrefixes.any(name::startsWith)

    fun isSdkType(type: Class<*>): Boolean {
        if (isSdkClass(type.name)) return true
        if (!Proxy.isProxyClass(type) && !type.name.startsWith("com.sun.proxy.") && !type.name.startsWith("jdk.proxy")) {
            return false
        }
        return type.interfaces.any { interfaceType -> isSdkClass(interfaceType.name) }
    }

    fun kind(type: Class<*>, methodName: String): AdvertisingIdentifierKind? {
        val classNames = buildList {
            add(type.name)
            type.interfaces.forEach { add(it.name) }
        }
        return kind(classNames, methodName)
    }

    fun kind(className: String, methodName: String): AdvertisingIdentifierKind? =
        kind(listOf(className), methodName)

    private fun kind(classNames: List<String>, methodName: String): AdvertisingIdentifierKind? {
        val method = methodName.uppercase(Locale.ROOT)
        return when {
            method == "GETADID" && PLATFORM_AD_ID in classNames -> AdvertisingIdentifierKind.GAID
            method in advertisingIdMethods && classNames.any {
                it.startsWith(GOOGLE_PREFIX) || it == "androidx.ads.identifier.AdvertisingIdInfo"
            } ->
                AdvertisingIdentifierKind.GAID
            method in advertisingIdMethods && classNames.any { it.startsWith(HUAWEI_PREFIX) } ->
                AdvertisingIdentifierKind.OAID
            method in oaidMethods && classNames.any(::isSdkClass) -> AdvertisingIdentifierKind.OAID
            method == "GETAAID" && classNames.any(::isSdkClass) -> AdvertisingIdentifierKind.MSA_AAID
            method in heytapMethods && classNames.any { it.startsWith(HEYTAP_PREFIX) } ->
                AdvertisingIdentifierKind.OAID
            else -> null
        }
    }

    fun needsOuidArgument(methodName: String): Boolean =
        methodName.equals("getSerID", ignoreCase = true) || methodName.equals("getOpenID", ignoreCase = true)

    fun requestsOaid(arguments: List<Any?>): Boolean =
        arguments.filterIsInstance<String>().any { it.equals("OUID", ignoreCase = true) }
}
