package io.github.lecheeel.guise.hook.profile

private val imeiMethods = setOf("getImei", "getPrimaryImei", "getImeiForSubscriber", "getImeiForPhone", "getImeiForSlot")
private val meidMethods = setOf("getMeid", "getMeidForSubscriber", "getMeidForPhone", "getMeidForSlot")
private val legacyMethods = setOf("getDeviceId", "getDeviceIdWithFeature", "getDeviceIdForPhone", "getDeviceIdForSubscriber")
private val imsiMethods = setOf("getSubscriberId", "getSubscriberIdForSubscriber", "getSubscriberIdForPhone")
private val iccidMethods = setOf("getSimSerialNumber", "getSimSerialNumberForSubscriber", "getIccSerialNumber",
    "getIccSerialNumberForSubscriber", "getIccId")
private val tacMethods = setOf("getTypeAllocationCode", "getTypeAllocationCodeForSlot")
private val manufacturerMethods = setOf("getManufacturerCode", "getManufacturerCodeForSlot")

internal val telephonyIdentifierMethods =
    (imeiMethods + meidMethods + legacyMethods + imsiMethods + iccidMethods + tacMethods + manufacturerMethods).toTypedArray()

internal fun HookProfiles.telephonyIdentifierFor(methodName: String, currentValue: String? = null): String? =
    when (methodName) {
        in imeiMethods ->
            imei?.takeIf { IdentifierFormats.isImei(it) }
        in meidMethods ->
            meid?.takeIf { IdentifierFormats.isMeid(it) }
        in legacyMethods ->
            if (IdentifierFormats.isMeid(currentValue)) {
                meid?.takeIf { IdentifierFormats.isMeid(it) } ?: imei?.takeIf { IdentifierFormats.isImei(it) }
            } else {
                imei?.takeIf { IdentifierFormats.isImei(it) } ?: meid?.takeIf { IdentifierFormats.isMeid(it) }
            }
        in imsiMethods ->
            imsi?.takeIf { IdentifierFormats.isImsi(it) }
        in iccidMethods -> iccid?.takeIf { IdentifierFormats.isIccid(it) }
        in tacMethods -> imei?.takeIf { IdentifierFormats.isImei(it) }?.take(8)
        in manufacturerMethods -> meid?.takeIf { IdentifierFormats.isMeid(it) }?.take(8)
        else -> null
    }
