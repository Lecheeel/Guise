package io.github.lecheeel.guise.hook.hooker.device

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
    private val scanManager: (Any) -> Any?,
    private val regularQueue: Method,
    val parseBatch: Method?,
    val fullBatch: Method?,
    private val disavowedLocation: Field?,
    private val locationDenylist: Field?,
    private val scanSettings: Field?,
) {
    fun hasRegularClients(owner: Any): Boolean? =
        scanManager(owner)?.let { (regularQueue.invoke(it) as Collection<*>).isNotEmpty() }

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
            }
            val client = fullBatch?.parameterTypes?.firstOrNull()
            val disavowed = (client?.field("hasDisavowedLocation") ?: client?.field("mHasDisavowedLocation"))
                ?.takeIf { it.type == Boolean::class.javaPrimitiveType }
            val denylist = native.declaringClass.field("mLocationDenylistPredicate")
                ?.takeIf { it.type == Predicate::class.java }
            val settings = (client?.field("settings") ?: client?.field("mSettings"))
                ?.takeIf { it.type == ScanSettings::class.java }
            return BluetoothScanDispatch(
                currentOwner, native, dispatch, { getter?.invoke(it) ?: manager?.get(it) }, regular,
                parseBatch.takeIf { denylist != null }, fullBatch.takeIf { disavowed != null && denylist != null && settings != null },
                disavowed, denylist, settings,
            )
        }

        private fun Method.isStaticGetter(): Boolean = Modifier.isStatic(modifiers) && parameterCount == 0

        private fun Method.isGetterOf(type: String): Boolean = parameterCount == 0 && returnType.name == type

        private fun Method.isScanDispatch(): Boolean =
            returnType == Void.TYPE && parameterTypes.contentEquals(scanSignature)

        private fun Method.accessible() = apply { isAccessible = true }

        private fun Class<*>.field(name: String): Field? =
            runCatching { getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
    }
}
