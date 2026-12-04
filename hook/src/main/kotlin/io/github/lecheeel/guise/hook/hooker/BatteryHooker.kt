package io.github.lecheeel.guise.hook.hooker

import android.content.Intent
import android.os.BatteryManager
import io.github.lecheeel.guise.hook.util.HookRuntime

internal class BatteryHooker(private val runtime: HookRuntime, private val level: Int) {
    fun install() {
        runtime.methods(BatteryManager::class.java.name, "queryProperty").filter {
            it.parameterTypes.singleOrNull() == Int::class.javaPrimitiveType && it.returnType == Long::class.javaPrimitiveType
        }.forEach { method ->
            runtime.after(method) { original, chain ->
                if (chain.args[0] == BatteryManager.BATTERY_PROPERTY_CAPACITY && original is Long && original in 0L..100L) {
                    level.toLong()
                } else original
            }
        }
        runtime.methods("android.app.ContextImpl", "registerReceiverInternal")
            .filter { it.returnType == Intent::class.java }
            .forEach { runtime.after(it) { original, _ -> (original as? Intent)?.withBatteryLevel(level) ?: original } }
        runtime.methods("android.app.LoadedApk\$ReceiverDispatcher", "performReceive")
            .filter { it.parameterTypes.firstOrNull() == Intent::class.java }
            .forEach { method ->
                runtime.before(method) { chain ->
                    val original = chain.args.firstOrNull() as? Intent ?: return@before null
                    val updated = original.withBatteryLevel(level)
                    if (updated === original) null else chain.args.toTypedArray().also { it[0] = updated }
                }
            }
    }
}

internal fun Intent.withBatteryLevel(level: Int): Intent {
    if (action != Intent.ACTION_BATTERY_CHANGED || !getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return this
    val previous = getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (scale <= 0 || previous !in 0..scale || (previous == level && scale == 100)) return this
    return Intent(this).apply {
        putExtra(BatteryManager.EXTRA_LEVEL, level)
        putExtra(BatteryManager.EXTRA_SCALE, 100)
    }
}
