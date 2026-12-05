package io.github.lecheeel.guise.hook.util

import android.app.Application
import android.util.Log
import io.github.lecheeel.guise.hook.BuildConfig
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationAudit
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** Small reflection layer over API 102 interceptors. No legacy Xposed bridge is used. */
internal class HookRuntime(
    private val module: XposedInterface,
    val classLoader: ClassLoader,
    val packageName: String,
    private val previousHooks: MutableMap<Executable, XposedInterface.HookHandle>,
    private val staticFields: MutableMap<Field, Array<Any?>>,
    private val installationAudit: HookInstallationAudit?,
) {
    private val installed = ConcurrentHashMap.newKeySet<Method>()

    fun withClassLoader(loader: ClassLoader) = HookRuntime(module, loader, packageName, previousHooks, staticFields, installationAudit)

    fun findClass(name: String): Class<*>? = runCatching {
        Class.forName(name, false, classLoader)
    }.getOrNull()

    fun currentApplication(): Application? = runCatching {
        findClass("android.app.ActivityThread")?.getMethod("currentApplication")?.invoke(null) as? Application
    }.getOrNull()?.takeIf { it.packageName == packageName }

    fun methods(type: String, vararg names: String): List<Method> {
        val clazz = findClass(type) ?: return emptyList()
        return generateSequence(clazz) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .filter { it.name in names && !Modifier.isAbstract(it.modifiers) }
            .distinctBy { it.name to it.parameterTypes.toList() }
            .toList()
    }

    fun replace(type: String, name: String, value: (XposedInterface.Chain) -> Any?) {
        methods(type, name).forEach { method ->
            install(method) { chain -> value(chain) }
        }
    }

    fun after(type: String, vararg names: String, transform: (Any?, XposedInterface.Chain) -> Any?) {
        methods(type, *names).forEach { after(it, transform) }
    }

    fun after(method: Method, transform: (Any?, XposedInterface.Chain) -> Any?) {
        install(method) { chain ->
            val original = chain.proceed()
            runCatching { transform(original, chain) }.getOrElse {
                warn("${method.declaringClass.name}.${method.name}", it)
                original
            }
        }
    }

    fun before(method: Method, arguments: (XposedInterface.Chain) -> Array<Any?>?) {
        install(method) { chain ->
            val args = runCatching { arguments(chain) }.getOrElse {
                warn(method.name, it)
                null
            }
            if (args == null) chain.proceed() else chain.proceed(args)
        }
    }

    fun around(method: Method, interceptor: XposedInterface.Hooker) = install(method, interceptor)

    private fun install(method: Method, interceptor: XposedInterface.Hooker): Boolean {
        if (!installed.add(method)) return false
        return try {
            val previous = previousHooks.remove(method)
            if (previous != null) {
                try {
                    previous.replaceHook(interceptor)
                    installationAudit?.interceptorRegistered()
                    return true
                } catch (error: Exception) {
                    warn("Cannot replace $method", error)
                    previous.unhook()
                }
            }
            module.hook(method).intercept(interceptor)
            installationAudit?.interceptorRegistered()
            true
        } catch (error: Throwable) {
            installed.remove(method)
            warn("Cannot hook $method", error)
            false
        }
    }

    fun setStaticField(type: Class<*>, name: String, value: Any) {
        var current: Class<*>? = type
        while (current != null) {
            val owner = current
            val field = runCatching { owner.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                runCatching {
                    field.isAccessible = true
                    staticFields.compute(field) { _, previous ->
                        val current = field.get(null)
                        val original = if (previous != null && current == previous[1]) previous[0] else current
                        field.set(null, value)
                        arrayOf(original, value)
                    }
                }.onSuccess { installationAudit?.staticFieldWritten() }
                    .onFailure { warn("Cannot set ${type.name}.$name", it) }
                return
            }
            current = current.superclass
        }
        warn("Missing field ${type.name}.$name", null)
    }

    fun warn(message: String, error: Throwable?) {
        installationAudit?.warning()
        module.log(Log.WARN, "GuiseHook", message, error)
    }

    fun debug(message: String) {
        if (BuildConfig.DEBUG) module.log(Log.DEBUG, "GuiseHook", message)
    }
}
