package io.github.lecheeel.guise.hook.hooker

import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** Hooks the common Google and manufacturer SDK return points without linking their SDKs. */
internal class AdIdentifierHooker(
    private val runtime: HookRuntime,
    private val profile: HookProfiles,
) {
    private val hookedClasses = ConcurrentHashMap.newKeySet<Class<*>>()

    fun install() {
        AdvertisingIdentifierTargets.knownClasses.forEach { name -> runtime.findClass(name)?.let(::hookClass) }
        runtime.previousHookOwners().filter(AdvertisingIdentifierTargets::isSdkType).forEach(::hookClass)
        for ((owner, method) in classLoadingMethods) {
            runtime.after(owner, method) { original, chain ->
                val name = chain.args.firstOrNull() as? String
                if (name != null && AdvertisingIdentifierTargets.isSdkClass(name) && original is Class<*>) hookClass(original)
                original
            }
        }
        runtime.after("java.lang.reflect.Proxy", "newProxyInstance") { original, _ ->
            original?.javaClass?.takeIf { AdvertisingIdentifierTargets.isSdkType(it) }?.let(::hookClass)
            original
        }
    }

    private fun hookClass(type: Class<*>) {
        if (!AdvertisingIdentifierTargets.isSdkType(type) || !hookedClasses.add(type)) return
        type.declaredMethods.forEach { method ->
            if (Modifier.isAbstract(method.modifiers) || method.returnType != String::class.java) return@forEach
            val value = configuredValue(type, method.name) ?: return@forEach
            runtime.after(method) { original, chain ->
                if (original !is String || original.isBlank() || original == ZERO_AD_ID) return@after original
                if (AdvertisingIdentifierTargets.needsOuidArgument(method.name) &&
                    !AdvertisingIdentifierTargets.requestsOaid(chain.args)
                ) return@after original
                value
            }
        }
    }

    private fun configuredValue(type: Class<*>, methodName: String): String? {
        val value = when (AdvertisingIdentifierTargets.kind(type, methodName)) {
            AdvertisingIdentifierKind.GAID -> profile.gaid
            AdvertisingIdentifierKind.OAID -> profile.oaid
            AdvertisingIdentifierKind.MSA_AAID -> profile.msaAaid
            null -> null
        }
        return value?.takeIf { IdentifierFormats.isAdvertisingIdentifier(it) }
    }

    private companion object {
        const val ZERO_AD_ID = "00000000-0000-0000-0000-000000000000"
        val classLoadingMethods = listOf(
            "java.lang.ClassLoader" to "loadClass",
            "dalvik.system.BaseDexClassLoader" to "findClass",
        )
    }
}
