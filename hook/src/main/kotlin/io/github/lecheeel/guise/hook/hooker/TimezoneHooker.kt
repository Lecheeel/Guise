package io.github.lecheeel.guise.hook.hooker

import io.github.lecheeel.guise.hook.util.HookRuntime
import io.github.libxposed.api.XposedInterface
import java.util.TimeZone

internal class TimezoneHooker(
    private val module: XposedInterface,
    val state: Array<TimeZone?> = arrayOfNulls(2),
) {
    fun install(runtime: HookRuntime, id: String) {
        val configured = TimeZone.getTimeZone(id)
        synchronized(TimeZone::class.java) {
            val current = TimeZone.getDefault()
            val original = if (state[CONFIGURED] == current) state[REQUESTED] else current
            check(runtime.around(setDefault) { chain ->
                synchronized(TimeZone::class.java) {
                    val active = state[CONFIGURED]
                    if (active == null) {
                        chain.proceed()
                    } else {
                        val requested = (chain.getArg(0) as TimeZone?)?.clone() as TimeZone?
                        chain.proceed(arrayOf<Any?>(active)).also { state[REQUESTED] = requested }
                    }
                }
            }) { "Could not intercept the process time zone setter" }
            setProcessDefault(configured)
            state[REQUESTED] = original
            state[CONFIGURED] = configured
        }
    }

    fun restore() {
        synchronized(TimeZone::class.java) {
            val active = state[CONFIGURED] ?: return
            try {
                if (TimeZone.getDefault() == active) setProcessDefault(state[REQUESTED])
            } finally {
                state[CONFIGURED] = null
                state[REQUESTED] = null
            }
        }
    }

    private fun setProcessDefault(value: TimeZone?) {
        module.getInvoker(setDefault).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(null, value)
    }

    private companion object {
        // Platform TimeZone objects can be retained across API 102 module classloader changes.
        const val CONFIGURED = 0
        const val REQUESTED = 1
        val setDefault = TimeZone::class.java.getMethod("setDefault", TimeZone::class.java)
    }
}
