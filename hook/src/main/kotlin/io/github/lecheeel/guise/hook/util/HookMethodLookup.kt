package io.github.lecheeel.guise.hook.util

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Reuses each class's reflection array within a synchronous installation pass. */
internal class HookMethodLookup(private val readDeclared: (Class<*>) -> Array<Method> = { it.declaredMethods }) {
    private var owner: Thread? = Thread.currentThread()
    private var declared: MutableMap<Class<*>, Array<Method>>? = HashMap()

    fun methods(type: Class<*>, names: Array<out String>): List<Method> {
        val visible = ArrayList<Method>()
        val signatures = HashSet<Signature>()
        val cache = if (Thread.currentThread() === owner) declared else null
        var current: Class<*>? = type
        while (current != null) {
            val ownerType = current
            val methods = cache?.getOrPut(ownerType) { readDeclared(ownerType) } ?: readDeclared(ownerType)
            for (method in methods) {
                if (method.name in names && !Modifier.isAbstract(method.modifiers) &&
                    signatures.add(Signature(method.name, method.parameterTypes.asList()))
                ) {
                    visible.add(method)
                }
            }
            current = ownerType.superclass
        }
        return visible
    }

    fun finish() {
        declared = null
        owner = null
    }

    private data class Signature(val name: String, val parameters: List<Class<*>>)
}
