package io.github.lecheeel.guise.hook.hooker.device

import android.annotation.SuppressLint
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.function.Predicate

internal class BluetoothScanDispatch private constructor(
    val currentOwner: () -> Any?,
    val onNativeResult: Method,
    val dispatchResult: Method,
    val onTrackingResult: Method?,
    private val scanManager: (Any) -> Any?,
    private val regularQueue: Method,
    private val scannerIdField: Field?,
    private val associatedDevices: Field?,
    private val hasScanResultPermission: Method?,
    private val matchesFilters: Method?,
    private val matchResultGetter: Method?,
    private val trackingInfoFactory: Method?,
    private val trackingInfoDispatcher: Method?,
    val parseBatch: Method?,
    val fullBatch: Method?,
    private val disavowedLocation: Field?,
    private val locationDenylist: Field?,
    private val scanSettings: Field?,
) {
    val supportsMatchTracking: Boolean
        get() = onTrackingResult != null && scannerIdField != null && hasScanResultPermission != null && matchesFilters != null &&
            (matchesFilters.returnType == Boolean::class.javaPrimitiveType || matchResultGetter != null) &&
            disavowedLocation != null && locationDenylist != null && trackingInfoFactory != null &&
            trackingInfoDispatcher != null

    val matchTrackingSupportSummary: String
        get() = listOf(
            "callback=${onTrackingResult != null}",
            "scannerId=${scannerIdField != null}",
            "permission=${hasScanResultPermission != null}",
            "filter=${matchesFilters != null}",
            "matchResult=${matchResultGetter != null || matchesFilters?.returnType == Boolean::class.javaPrimitiveType}",
            "location=${disavowedLocation != null && locationDenylist != null}",
            "event=${trackingInfoFactory != null && trackingInfoDispatcher != null}",
        ).joinToString()

    private val matchModeGetter by lazy(::findMatchModeGetter)

    @SuppressLint("SoonBlockedPrivateApi")
    private fun findMatchModeGetter(): Method? =
        // Bluetooth's hidden accessor can be blocked by the platform. In that case, use sticky matching.
        runCatching { ScanSettings::class.java.getDeclaredMethod("getMatchMode").apply { isAccessible = true } }
            .getOrNull()

    fun hasRegularClients(owner: Any): Boolean? =
        scanManager(owner)?.let { (regularQueue.invoke(it) as Collection<*>).isNotEmpty() }

    fun regularClients(owner: Any): Collection<*>? =
        scanManager(owner)?.let { regularQueue.invoke(it) as Collection<*> }

    fun scannerId(client: Any): Int? = scannerIdField?.getInt(client)

    fun callbackType(client: Any): Int = (checkNotNull(scanSettings).get(client) as ScanSettings).callbackType

    fun requiredSightings(client: Any): Int =
        if (runCatching { matchModeGetter?.invoke(checkNotNull(scanSettings).get(client)) as? Int }.getOrNull() ==
            ScanSettings.MATCH_MODE_AGGRESSIVE
        ) {
            AGGRESSIVE_SIGHTINGS
        } else {
            STICKY_SIGHTINGS
        }

    fun permitsTrackingResult(owner: Any, client: Any, result: ScanResult, address: String): Boolean =
        trackingResultRejection(owner, client, result, address) == null

    fun trackingPermissionDetails(owner: Any, client: Any): String {
        val flags = generateSequence(client.javaClass) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .filter { it.type == Boolean::class.javaPrimitiveType &&
                (it.name.contains("location", ignoreCase = true) || it.name.contains("permission", ignoreCase = true))
            }
            .mapNotNull { field ->
                runCatching {
                    field.isAccessible = true
                    "${field.name}=${field.getBoolean(client)}"
                }.getOrNull()
            }
            .joinToString()
        val hasPermission = runCatching { hasScanResultPermission?.invoke(owner, client) }.getOrNull()
        return "hasScanResultPermission=$hasPermission, $flags"
    }

    fun trackingResultRejection(owner: Any, client: Any, result: ScanResult, address: String): String? {
        if (checkNotNull(disavowedLocation).getBoolean(client) && denylist(owner).test(result)) {
            return "location denylist"
        }

        val hasPermission = hasScanResultPermission?.invoke(owner, client) as? Boolean ?: return "scan permission"
        val hasAssociation = !hasPermission &&
            (associatedDevices?.get(client) as? Collection<*>)?.any { associated ->
                (associated as? String)?.equals(address, ignoreCase = true) == true
            } == true
        if (!hasPermission && !hasAssociation) return "scan permission"

        val matcher = matchesFilters ?: return "scan filters"
        val receiver = if (Modifier.isStatic(matcher.modifiers)) null else owner
        val matches = if (matcher.parameterCount == 3) {
            matcher.invoke(receiver, client, result, address)
        } else {
            matcher.invoke(receiver, client, result)
        }
        val matched = when (matches) {
            is Boolean -> matches
            null -> false
            else -> matchResultGetter?.invoke(matches) as? Boolean == true
        }
        return if (matched) null else "scan filters"
    }

    fun dispatchTrackingResult(
        owner: Any,
        scanner: Int,
        address: String,
        addressType: Int,
        bytes: ByteArray,
        txPowerDbm: Int?,
        rssiDbm: Int,
        state: Int,
    ) {
        val event = checkNotNull(trackingInfoFactory).invoke(
            owner,
            scanner,
            bytes.size,
            bytes,
            0,
            byteArrayOf(),
            0,
            state,
            0,
            address,
            addressType,
            txPowerDbm ?: ScanResult.TX_POWER_NOT_PRESENT,
            rssiDbm,
            0,
        )
        checkNotNull(trackingInfoDispatcher).invoke(owner, event)
    }

    fun fullBatchDenylist(owner: Any, client: Any): Predicate<ScanResult>? {
        if (!checkNotNull(disavowedLocation).getBoolean(client)) return null
        return denylist(owner)
    }

    fun usesLegacyScan(client: Any): Boolean =
        (checkNotNull(scanSettings).get(client) as ScanSettings).legacy

    fun denylist(owner: Any): Predicate<ScanResult> {
        @Suppress("UNCHECKED_CAST")
        return checkNotNull(checkNotNull(locationDenylist).get(owner) as? Predicate<ScanResult>)
    }

    companion object {
        private const val GATT = "com.android.bluetooth.gatt.GattService"
        private const val ADAPTER = "com.android.bluetooth.btservice.AdapterService"
        private const val CONTROLLER = "com.android.bluetooth.le_scan.ScanController"
        private const val TRANSITIONAL = "com.android.bluetooth.le_scan.TransitionalScanHelper"
        private val integer = Int::class.javaPrimitiveType
        private val scanSignature = arrayOf(
            integer, integer, String::class.java, integer, integer, integer, integer, integer, integer,
            ByteArray::class.java, String::class.java,
        )
        private val batchSignature = arrayOf(integer, integer, ByteArray::class.java)

        fun find(runtime: HookRuntime): BluetoothScanDispatch? {
            val adapter = runtime.methods(ADAPTER, "getAdapterService").firstOrNull { it.isStaticGetter() }?.accessible()
            val controller = adapter?.returnType?.field("mScanController")
            fun currentController(): Any? = adapter?.invoke(null)?.let { controller?.get(it) }
            if (controller != null) {
                bind(runtime, CONTROLLER, ::currentController)?.let { return it }
            }

            val gatt = runtime.methods(GATT, "getGattService").firstOrNull { it.isStaticGetter() }?.accessible()
            val transitional = runtime.methods(CONTROLLER, "getTransitionalScanHelper")
                .firstOrNull { it.isGetterOf(TRANSITIONAL) }?.accessible()
            val legacyHelper = runtime.methods(GATT, "getTransitionalScanHelper")
                .firstOrNull { it.isGetterOf(TRANSITIONAL) }?.accessible()
            if ((controller != null && transitional != null) || (gatt != null && legacyHelper != null)) {
                bind(runtime, TRANSITIONAL) {
                    currentController()?.let { transitional?.invoke(it) }
                        ?: gatt?.invoke(null)?.let { legacyHelper?.invoke(it) }
                }?.let { return it }
            }
            return gatt?.let { bind(runtime, GATT) { it.invoke(null) } }
        }

        private fun bind(runtime: HookRuntime, owner: String, currentOwner: () -> Any?): BluetoothScanDispatch? {
            val native = runtime.methods(owner, "onScanResult").firstOrNull { it.isScanDispatch() } ?: return null
            val dispatch = runtime.methods(owner, "onScanResultInternal").firstOrNull { it.isScanDispatch() }
                ?.accessible() ?: return null
            val getter = runtime.methods(owner, "getScanManager").firstOrNull { it.parameterCount == 0 }?.accessible()
            val manager = native.declaringClass.field("mScanManager")
            val managerClass = getter?.returnType ?: manager?.type ?: return null
            val regular = runtime.methods(managerClass.name, "getRegularScanQueue").firstOrNull {
                it.parameterCount == 0 && Collection::class.java.isAssignableFrom(it.returnType)
            }?.accessible() ?: return null
            val parseBatch = runtime.methods(owner, "parseBatchScanResults").firstOrNull {
                it.parameterTypes.contentEquals(batchSignature) && it.returnType == Set::class.java
            }
            val fullBatch = runtime.methods(owner, "deliverBatchScan").firstOrNull {
                it.parameterCount == 2 && it.parameterTypes[1] == Set::class.java && it.returnType == Void.TYPE
            }?.accessible()
            val client = fullBatch?.parameterTypes?.firstOrNull()
            val scannerId = (client?.field("scannerId") ?: client?.field("mScannerId"))
                ?.takeIf { it.type == Int::class.javaPrimitiveType }
            val associatedDevices = client?.field("associatedDevices") ?: client?.field("mAssociatedDevices")
            val permission = runtime.methods(owner, "hasScanResultPermission").firstOrNull {
                it.parameterCount == 1 && it.parameterTypes[0] == client && it.returnType == Boolean::class.javaPrimitiveType
            }?.accessible()
            val filterMatcher = runtime.methods(owner, "matchesFilters").firstOrNull {
                it.parameterCount == 3 && it.parameterTypes[0] == client &&
                    it.parameterTypes[1] == ScanResult::class.java && it.parameterTypes[2] == String::class.java &&
                    it.returnsFilterMatch()
            }?.accessible() ?: runtime.methods(owner, "matchesFilters").firstOrNull {
                it.parameterCount == 2 && it.parameterTypes[0] == client &&
                    it.parameterTypes[1] == ScanResult::class.java && it.returnsFilterMatch()
            }?.accessible()
            val matchResultGetter = filterMatcher?.takeIf {
                it.returnType != Boolean::class.javaPrimitiveType
            }?.findMatchResultGetter()
            val trackingFactory = runtime.methods(owner, "createOnTrackAdvFoundLostObject").firstOrNull {
                it.parameterCount == 13 && it.returnType.name.endsWith("AdvtFilterOnFoundOnLostInfo")
            }?.accessible()
            val trackingInfoClass = trackingFactory?.returnType
            val trackingDispatcher = trackingInfoClass?.let { infoClass ->
                runtime.methods(owner, "onTrackAdvFoundLost").firstOrNull {
                    it.parameterCount == 1 && it.parameterTypes[0] == infoClass
                }?.accessible()
            }
            val disavowed = (client?.field("hasDisavowedLocation") ?: client?.field("mHasDisavowedLocation"))
                ?.takeIf { it.type == Boolean::class.javaPrimitiveType }
            val denylist = native.declaringClass.field("mLocationDenylistPredicate")
                ?.takeIf { it.type == Predicate::class.java }
            val settings = (client?.field("settings") ?: client?.field("mSettings"))
                ?.takeIf { it.type == ScanSettings::class.java }
            return BluetoothScanDispatch(
                currentOwner, native, dispatch, trackingDispatcher,
                { getter?.invoke(it) ?: manager?.get(it) }, regular,
                scannerId, associatedDevices, permission, filterMatcher, matchResultGetter, trackingFactory, trackingDispatcher,
                parseBatch.takeIf { denylist != null }, fullBatch.takeIf { disavowed != null && denylist != null && settings != null },
                disavowed, denylist, settings,
            )
        }

        private fun Method.isStaticGetter(): Boolean = Modifier.isStatic(modifiers) && parameterCount == 0

        private fun Method.isGetterOf(type: String): Boolean = parameterCount == 0 && returnType.name == type

        private fun Method.returnsFilterMatch(): Boolean =
            returnType == Boolean::class.javaPrimitiveType || findMatchResultGetter() != null

        private fun Method.findMatchResultGetter(): Method? =
            generateSequence(returnType) { it.superclass }
                .flatMap { it.declaredMethods.asSequence() }
                .firstOrNull {
                    it.name == "getMatches" && it.parameterCount == 0 &&
                        it.returnType == Boolean::class.javaPrimitiveType
                }
                ?.accessible()

        private fun Method.isScanDispatch(): Boolean =
            returnType == Void.TYPE && parameterTypes.contentEquals(scanSignature)

        private fun Method.accessible() = apply { isAccessible = true }

        private fun Class<*>.field(name: String): Field? = generateSequence(this) { it.superclass }
            .mapNotNull { current -> runCatching { current.getDeclaredField(name) }.getOrNull() }
            .firstOrNull()
            ?.apply { isAccessible = true }

        private const val AGGRESSIVE_SIGHTINGS = 1
        private const val STICKY_SIGHTINGS = 4
    }
}
