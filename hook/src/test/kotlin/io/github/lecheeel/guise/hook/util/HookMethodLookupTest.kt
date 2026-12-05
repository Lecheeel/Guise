package io.github.lecheeel.guise.hook.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

class HookMethodLookupTest {
    @Test
    fun retainsLookupOrderAndSignatureRulesForOverloadsOverridesAndBridges() {
        val type = Child::class.java
        val names = arrayOf("status", "value", "missing", "status")
        val expected = previousLookup(type, names)
        val actual = HookMethodLookup().methods(type, names)
        assertEquals(expected, actual)
        assertEquals(1, actual.count { it.name == "value" })
        assertSame(Child::class.java, actual.single { it.name == "status" && it.parameterCount == 0 }.declaringClass)
        assertSame(Parent::class.java, actual.single { it.name == "status" && it.parameterCount == 1 }.declaringClass)
    }

    @Test
    fun reusesClassReadsOnlyWithinTheInstallationThread() {
        val reads = ConcurrentHashMap<Class<*>, Int>()
        val lookup = HookMethodLookup { type ->
            reads.merge(type, 1, Int::plus)
            type.declaredMethods
        }
        val type = Child::class.java
        lookup.methods(type, arrayOf("status"))
        lookup.methods(type, arrayOf("value"))
        assertEquals(setOf(1), reads.values.toSet())

        thread { lookup.methods(type, arrayOf("status")) }.join()
        lookup.methods(type, arrayOf("status"))
        assertEquals(setOf(2), reads.values.toSet())

        lookup.finish()
        lookup.methods(type, arrayOf("status"))
        lookup.methods(type, arrayOf("value"))
        assertEquals(setOf(4), reads.values.toSet())
    }

    private fun previousLookup(type: Class<*>, names: Array<String>): List<Method> =
        generateSequence(type) { it.superclass }
            .flatMap { it.declaredMethods.asSequence() }
            .filter { it.name in names && !Modifier.isAbstract(it.modifiers) }
            .distinctBy { it.name to it.parameterTypes.toList() }
            .toList()

    private abstract class Parent<T> {
        open fun status() = "parent"

        fun status(code: Int) = code.toString()

        abstract fun value(): T
    }

    private class Child : Parent<String>() {
        override fun status() = "child"

        override fun value() = "bridge"
    }
}
