package io.github.lecheeel.guise.hook.hooker

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.lang.reflect.Method
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Applies a per-app screenshot policy while retaining the app's original secure-window choice. */
internal class ScreenshotHooker(
    private val runtime: HookRuntime,
    private val allowScreenshots: Boolean,
    restoredState: Array<*>? = null,
) {
    private val windowStates = WeakHashMap<Window, Boolean>()
    private val viewStates = WeakHashMap<View, ViewState>()
    private val internalChange = ThreadLocal.withInitial<Boolean> { false }

    init {
        restoreSnapshot(restoredState)
    }

    val reloadState: Array<Any?>
        get() {
            val entries = mutableListOf<Any?>()
            synchronized(windowStates) {
                windowStates.forEach { (window, secure) ->
                    entries.add(arrayOf(WINDOW_ENTRY, window, secure))
                }
            }
            synchronized(viewStates) {
                viewStates.forEach { (view, state) ->
                    state.windowManager.get()?.let { manager ->
                        entries.add(arrayOf(VIEW_ENTRY, view, manager, state.secure))
                    }
                }
            }
            return entries.toTypedArray()
        }

    fun install() {
        installWindowMethods()
        installActivityLifecycle()
        installWindowManagerMethods()
        currentActivityWindows().forEach(::rememberInitialWindowState)
        restoreSnapshotToPolicy()
    }

    private fun installWindowMethods() {
        runtime.methods(Window::class.java.name, "setFlags")
            .filter { method ->
                method.parameterTypes.size == 2 &&
                    method.parameterTypes[0] == Integer.TYPE &&
                    method.parameterTypes[1] == Integer.TYPE
            }
            .forEach { method ->
                runtime.around(method) { chain ->
                    if (internalChange.get() == true) return@around chain.proceed()
                    val arguments = chain.args.toTypedArray()
                    val flags = arguments.getOrNull(0) as? Int ?: return@around chain.proceed()
                    val mask = arguments.getOrNull(1) as? Int ?: return@around chain.proceed()
                    val window = chain.thisObject as? Window
                    if (window != null && mask and SecureWindowPolicy.FLAG_SECURE != 0) {
                        rememberWindowState(window, flags and SecureWindowPolicy.FLAG_SECURE != 0)
                    }
                    val updated = SecureWindowPolicy.setFlags(flags, mask, allowScreenshots)
                    if (updated == flags) chain.proceed() else {
                        arguments[0] = updated
                        withInternalChange { chain.proceed(arguments) }
                    }
                }
            }

        runtime.methods(Window::class.java.name, "addFlags")
            .filter { method -> method.parameterTypes.singleOrNull() == Integer.TYPE }
            .forEach { method ->
                runtime.around(method) { chain ->
                    if (internalChange.get() == true) return@around chain.proceed()
                    val arguments = chain.args.toTypedArray()
                    val flags = arguments.firstOrNull() as? Int ?: return@around chain.proceed()
                    val window = chain.thisObject as? Window
                    if (window != null && flags and SecureWindowPolicy.FLAG_SECURE != 0) {
                        rememberWindowState(window, secure = true)
                    }
                    val updated = SecureWindowPolicy.addFlags(flags, allowScreenshots)
                    if (updated == flags) chain.proceed() else {
                        arguments[0] = updated
                        withInternalChange { chain.proceed(arguments) }
                    }
                }
            }

        runtime.methods(Window::class.java.name, "clearFlags")
            .filter { method -> method.parameterTypes.singleOrNull() == Integer.TYPE }
            .forEach { method ->
                runtime.around(method) { chain ->
                    if (internalChange.get() == true) return@around chain.proceed()
                    val arguments = chain.args.toTypedArray()
                    val flags = arguments.firstOrNull() as? Int ?: return@around chain.proceed()
                    val window = chain.thisObject as? Window
                    if (window != null && flags and SecureWindowPolicy.FLAG_SECURE != 0) {
                        rememberWindowState(window, secure = false)
                    }
                    val updated = SecureWindowPolicy.clearFlags(flags, allowScreenshots)
                    if (updated == flags) chain.proceed() else {
                        arguments[0] = updated
                        withInternalChange { chain.proceed(arguments) }
                    }
                }
            }

        runtime.methods(Window::class.java.name, "setAttributes")
            .filter { method -> method.parameterTypes.singleOrNull() == WindowManager.LayoutParams::class.java }
            .forEach { method ->
                runtime.around(method) { chain ->
                    if (internalChange.get() == true) return@around chain.proceed()
                    val arguments = chain.args.toTypedArray()
                    val attributes = arguments.firstOrNull() as? WindowManager.LayoutParams
                        ?: return@around chain.proceed()
                    val window = chain.thisObject as? Window
                    window?.let { rememberWindowState(it, attributes.flags and SecureWindowPolicy.FLAG_SECURE != 0) }
                    val updatedFlags = SecureWindowPolicy.layoutFlags(attributes.flags, allowScreenshots)
                    if (updatedFlags == attributes.flags) return@around chain.proceed()
                    arguments[0] = attributes.copyWithFlags(updatedFlags)
                    withInternalChange { chain.proceed(arguments) }
                }
            }
    }

    private fun installActivityLifecycle() {
        runtime.methods(Activity::class.java.name, "onCreate", "onResume")
            .filter(::isActivityLifecycleMethod)
            .forEach { method ->
                runtime.after(method) { result, chain ->
                    val activity = chain.thisObject as? Activity ?: return@after result
                    runOnMain {
                        val window = activity.window
                        rememberInitialWindowState(window)
                        applyWindowPolicy(window)
                    }
                    result
                }
            }
    }

    private fun isActivityLifecycleMethod(method: Method): Boolean = when (method.name) {
        "onCreate" -> method.parameterTypes.contentEquals(arrayOf(Bundle::class.java))
        "onResume" -> method.parameterCount == 0
        else -> false
    }

    private fun installWindowManagerMethods() {
        runtime.methods("android.view.WindowManagerImpl", "addView", "updateViewLayout")
            .filter { method ->
                val parameters = method.parameterTypes
                parameters.size == 2 && parameters[0] == View::class.java &&
                    ViewGroup.LayoutParams::class.java.isAssignableFrom(parameters[1])
            }
            .forEach { method ->
                runtime.around(method) { chain ->
                    if (internalChange.get() == true) return@around chain.proceed()
                    val arguments = chain.args.toTypedArray()
                    val view = arguments.getOrNull(0) as? View ?: return@around chain.proceed()
                    val attributes = arguments.getOrNull(1) as? WindowManager.LayoutParams
                        ?: return@around chain.proceed()
                    val manager = chain.thisObject as? WindowManager ?: return@around chain.proceed()
                    rememberViewState(view, manager, attributes.flags and SecureWindowPolicy.FLAG_SECURE != 0)
                    val updatedFlags = SecureWindowPolicy.layoutFlags(attributes.flags, allowScreenshots)
                    if (updatedFlags == attributes.flags) return@around chain.proceed()
                    arguments[1] = attributes.copyWithFlags(updatedFlags)
                    withInternalChange { chain.proceed(arguments) }
                }
            }
    }

    private fun rememberInitialWindowState(window: Window) {
        synchronized(windowStates) {
            if (window !in windowStates) {
                windowStates[window] = window.attributes.flags and SecureWindowPolicy.FLAG_SECURE != 0
            }
        }
    }

    private fun rememberWindowState(window: Window, secure: Boolean) {
        synchronized(windowStates) {
            windowStates[window] = secure
        }
    }

    private fun rememberViewState(view: View, manager: WindowManager, secure: Boolean) {
        synchronized(viewStates) {
            viewStates[view] = ViewState(WeakReference(manager), secure)
        }
    }

    private fun currentActivityWindows(): List<Window> = runCatching {
        val activityThread = runtime.findClass("android.app.ActivityThread") ?: return emptyList()
        val thread = activityThread.getDeclaredMethod("currentActivityThread").apply { isAccessible = true }
            .invoke(null) ?: return emptyList()
        val records = readField(thread, "mActivities") as? Map<*, *> ?: return emptyList()
        records.values.mapNotNull { record ->
            val activity = record?.let { readField(it, "activity") as? Activity }
                ?.takeUnless { it.isFinishing || it.isDestroyed }
            activity?.window
        }
    }.getOrDefault(emptyList())

    private fun readField(instance: Any, name: String): Any? {
        var current: Class<*>? = instance.javaClass
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) return runCatching {
                field.isAccessible = true
                field.get(instance)
            }.getOrNull()
            current = current.superclass
        }
        return null
    }

    private fun restoreSnapshot(restoredState: Array<*>?) {
        restoredState.orEmpty().forEach { rawEntry ->
            val entry = rawEntry as? Array<*> ?: return@forEach
            when (entry.firstOrNull()) {
                WINDOW_ENTRY -> {
                    val window = entry.getOrNull(1) as? Window ?: return@forEach
                    val secure = entry.getOrNull(2) as? Boolean ?: return@forEach
                    synchronized(windowStates) { windowStates[window] = secure }
                }

                VIEW_ENTRY -> {
                    val view = entry.getOrNull(1) as? View ?: return@forEach
                    val manager = entry.getOrNull(2) as? WindowManager ?: return@forEach
                    val secure = entry.getOrNull(3) as? Boolean ?: return@forEach
                    synchronized(viewStates) {
                        viewStates[view] = ViewState(WeakReference(manager), secure)
                    }
                }
            }
        }
    }

    private fun restoreSnapshotToPolicy() {
        val windows = synchronized(windowStates) { windowStates.keys.toList() }
        windows.forEach { window -> runOnMain { applyWindowPolicy(window) } }

        val views = synchronized(viewStates) {
            viewStates.mapNotNull { (view, state) -> state.windowManager.get()?.let { view to it } }
        }
        views.forEach { (view, manager) -> runOnMain { applyViewPolicy(view, manager) } }
    }

    private fun applyWindowPolicy(window: Window) {
        withInternalChange {
            if (allowScreenshots) window.clearFlags(SecureWindowPolicy.FLAG_SECURE)
            else window.addFlags(SecureWindowPolicy.FLAG_SECURE)
        }
    }

    private fun applyViewPolicy(view: View, manager: WindowManager) {
        val attributes = view.layoutParams as? WindowManager.LayoutParams ?: return
        val updatedFlags = SecureWindowPolicy.layoutFlags(attributes.flags, allowScreenshots)
        if (updatedFlags == attributes.flags) return
        val copy = attributes.copyWithFlags(updatedFlags)
        runCatching {
            withInternalChange { manager.updateViewLayout(view, copy) }
        }.onFailure { runtime.warn("Cannot update screenshot policy for a window view", it) }
    }

    private inline fun <T> withInternalChange(block: () -> T): T {
        val wasInternal = internalChange.get()
        internalChange.set(true)
        return try {
            block()
        } finally {
            internalChange.set(wasInternal)
        }
    }

    private fun WindowManager.LayoutParams.copyWithFlags(flags: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams().also { copy ->
            copy.copyFrom(this)
            copy.flags = flags
        }

    private fun runOnMain(action: () -> Unit) {
        val mainLooper = Looper.getMainLooper()
        if (Looper.myLooper() == mainLooper) action() else Handler(mainLooper).post(action)
    }

    private data class ViewState(val windowManager: WeakReference<WindowManager>, val secure: Boolean)

    companion object {
        private const val WINDOW_ENTRY = "window"
        private const val VIEW_ENTRY = "view"

        /** Restores app-owned flag values after API 102 retires this feature's hooks. */
        fun restoreState(state: Array<*>?) {
            state.orEmpty().forEach { rawEntry ->
                val entry = rawEntry as? Array<*> ?: return@forEach
                when (entry.firstOrNull()) {
                    WINDOW_ENTRY -> {
                        val window = entry.getOrNull(1) as? Window ?: return@forEach
                        val secure = entry.getOrNull(2) as? Boolean ?: return@forEach
                        runOnMain { setWindowSecure(window, secure) }
                    }

                    VIEW_ENTRY -> {
                        val view = entry.getOrNull(1) as? View ?: return@forEach
                        val manager = entry.getOrNull(2) as? WindowManager ?: return@forEach
                        val secure = entry.getOrNull(3) as? Boolean ?: return@forEach
                        runOnMain {
                            val attributes = view.layoutParams as? WindowManager.LayoutParams ?: return@runOnMain
                            val copy = WindowManager.LayoutParams().apply {
                                copyFrom(attributes)
                                flags = if (secure) flags or WindowManager.LayoutParams.FLAG_SECURE
                                else flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                            }
                            runCatching { manager.updateViewLayout(view, copy) }
                                .onFailure { Log.w("GuiseHook", "Could not restore a window layout", it) }
                        }
                    }
                }
            }
        }

        private fun runOnMain(action: () -> Unit) {
            val mainLooper = Looper.getMainLooper()
            if (Looper.myLooper() == mainLooper) action() else Handler(mainLooper).post(action)
        }

        private fun setWindowSecure(window: Window, secure: Boolean) {
            if (secure) window.addFlags(SecureWindowPolicy.FLAG_SECURE)
            else window.clearFlags(SecureWindowPolicy.FLAG_SECURE)
        }
    }
}
