package io.github.lecheeel.guise.hook.hooker.device

import android.content.Intent
import android.os.BatteryManager
import android.os.Binder
import android.os.Process
import io.github.lecheeel.guise.hook.hooker.withBatteryLevel
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.lang.reflect.Modifier

internal class DeviceBatteryHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
    private val modulePackage: String,
) {
    fun install() {
        installPropertyQuery()
        installStickyQuery()
        installModernBroadcasts()
        installLegacyBroadcasts()
    }

    private fun installPropertyQuery() {
        val property = runtime.findClass("android.os.BatteryProperty") ?: return
        val getLong = property.getMethod("getLong")
        val setLong = property.getMethod("setLong", Long::class.javaPrimitiveType)
        runtime.methods("com.android.server.BatteryService\$BatteryPropertiesRegistrar", "getProperty").filter {
            it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType, property)) &&
                it.returnType == Int::class.javaPrimitiveType
        }.forEach { method ->
            runtime.after(method) { original, chain ->
                if (original == 0 && chain.args[0] == BatteryManager.BATTERY_PROPERTY_CAPACITY &&
                    Process.isApplicationUid(Binder.getCallingUid())
                ) {
                    val level = source.profile.reportedBatteryLevel
                    val result = chain.args[1]
                    if (level != null && result != null && (getLong.invoke(result) as Long) in 0L..100L) {
                        setLong.invoke(result, level.toLong())
                    }
                }
                original
            }
        }
    }

    private fun installStickyQuery() {
        runtime.methods("com.android.server.am.ActivityManagerService", "registerReceiverWithFeature", "registerReceiver")
            .filter { it.returnType == Intent::class.java }
            .forEach { method ->
                val packageIndex = method.parameterTypes.indexOf(String::class.java)
                val receiverIndex = method.parameterTypes.indexOfFirst { it.name == "android.content.IIntentReceiver" }
                runtime.after(method) { original, chain ->
                    val intent = original as? Intent ?: return@after original
                    if (intent.action != Intent.ACTION_BATTERY_CHANGED || !Process.isApplicationUid(Binder.getCallingUid())) {
                        return@after original
                    }
                    // A one-shot capture in the management app needs the real sticky reading.
                    if (packageIndex >= 0 && receiverIndex >= 0 && chain.args[receiverIndex] == null &&
                        chain.args[packageIndex] == modulePackage
                    ) return@after original
                    source.profile.reportedBatteryLevel?.let(intent::withBatteryLevel) ?: original
                }
            }
    }

    private fun installModernBroadcasts() {
        val record = "com.android.server.am.BroadcastRecord"
        val getReceiverUid = runtime.methods(record, "getReceiverUid").firstOrNull {
            Modifier.isStatic(it.modifiers) && it.parameterTypes.singleOrNull() == Any::class.java &&
                it.returnType == Int::class.javaPrimitiveType
        }?.apply { isAccessible = true } ?: return
        runtime.methods(record, "getReceiverIntent").filter {
            it.returnType == Intent::class.java && it.parameterTypes.singleOrNull() == Any::class.java
        }.forEach { method ->
            runtime.after(method) { original, chain ->
                val intent = original as? Intent ?: return@after original
                if (intent.action != Intent.ACTION_BATTERY_CHANGED) return@after original
                val level = source.profile.reportedBatteryLevel ?: return@after original
                val uid = getReceiverUid.invoke(null, chain.args[0]) as Int
                if (Process.isApplicationUid(uid)) intent.withBatteryLevel(level) else original
            }
        }
    }

    private fun installLegacyBroadcasts() {
        val process = runtime.findClass("com.android.server.am.ProcessRecord") ?: return
        val getUid = process.getDeclaredField("uid").apply { isAccessible = true }
        for (queue in listOf("com.android.server.am.BroadcastQueueImpl", "com.android.server.am.BroadcastQueue")) {
            runtime.methods(queue, "performReceiveLocked").forEach { method ->
                val intentIndex = method.parameterTypes.indexOf(Intent::class.java)
                val processIndex = method.parameterTypes.indexOf(process)
                if (intentIndex < 0 || processIndex < 0) return@forEach
                runtime.before(method) { chain ->
                    val intent = chain.args[intentIndex] as? Intent ?: return@before null
                    if (intent.action != Intent.ACTION_BATTERY_CHANGED) return@before null
                    val level = source.profile.reportedBatteryLevel ?: return@before null
                    val app = chain.args[processIndex] ?: return@before null
                    if (!Process.isApplicationUid(getUid.getInt(app))) return@before null
                    val updated = intent.withBatteryLevel(level)
                    if (updated === intent) null else chain.args.toTypedArray().also { it[intentIndex] = updated }
                }
            }
        }
    }
}
