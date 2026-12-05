package io.github.lecheeel.guise.hook.hooker

import android.annotation.SuppressLint
import android.content.Context
import android.os.LocaleList
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.lang.reflect.Method
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

internal class LocaleHooker(private val runtime: HookRuntime, inheritedState: Array<*>?) {
    private val requested = AtomicReference(LocaleDefaults.fromState(inheritedState) ?: LocaleDefaults.capture())
    private val writingDefaults = ThreadLocal<Boolean>()
    private val readingPlatformLocale = ThreadLocal<Boolean>()
    @Volatile private var configured: LocaleList? = null

    val isReadingPlatformLocale: Boolean get() = readingPlatformLocale.get() == true
    val reloadState: Array<Any> get() = requested.get().toState()

    fun install(locale: Locale) {
        val setLocaleList = checkNotNull(listSetter) { "The platform locale list setter is unavailable" }
        val locales = LocaleList(locale)
        check(runtime.around(setLocaleList) { chain ->
            val active = configured
            val list = chain.getArg(0) as? LocaleList
            val index = chain.getArg(1) as Int
            if (active == null || writingDefaults.get() == true || list == null || index !in 0 until list.size()) {
                chain.proceed()
            } else {
                writingDefaults.marked { chain.proceed(arrayOf(active, 0)) }.also {
                    val selected = list[index]
                    requested.set(LocaleDefaults(list, index, selected, selected, selected))
                }
            }
        }) { "Could not intercept the Android locale list setter" }
        check(runtime.around(Locale::class.java.getMethod("setDefault", Locale::class.java)) { chain ->
            val active = configured
            val localeRequest = chain.getArg(0) as? Locale
            if (active == null || writingDefaults.get() == true || localeRequest == null) {
                chain.proceed()
            } else {
                writingDefaults.marked { chain.proceed(arrayOf(active[0])) }.also {
                    requested.updateAndGet { it.copy(locale = localeRequest, display = localeRequest, format = localeRequest) }
                }
            }
        }) { "Could not intercept the Java locale setter" }
        check(runtime.around(categorySetter) { chain ->
            val active = configured
            val category = chain.getArg(0) as? Locale.Category
            val localeRequest = chain.getArg(1) as? Locale
            if (active == null || writingDefaults.get() == true || category == null || localeRequest == null) {
                chain.proceed()
            } else {
                chain.proceed(arrayOf(category, active[0])).also {
                    requested.updateAndGet {
                        when (category) {
                            Locale.Category.DISPLAY -> it.copy(display = localeRequest)
                            Locale.Category.FORMAT -> it.copy(format = localeRequest)
                        }
                    }
                }
            }
        }) { "Could not intercept the Java locale category setter" }

        // Android derives the next process default from the app's real resource configuration.
        // Let it calculate that value before the list setter substitutes the configured locale.
        for (type in listOf("android.app.ConfigurationController", "android.app.ActivityThread")) {
            runtime.methods(type, "updateLocaleListFromAppContext")
                .filter { method ->
                    val parameters = method.parameterTypes
                    parameters.contentEquals(arrayOf(Context::class.java)) ||
                        parameters.contentEquals(arrayOf(Context::class.java, LocaleList::class.java))
                }
                .forEach { method ->
                    runtime.around(method) { chain -> readingPlatformLocale.marked { chain.proceed() } }
                }
        }

        writingDefaults.marked { LocaleList.setDefault(locales) }
        configured = locales
    }

    private data class LocaleDefaults(
        val locales: LocaleList,
        val index: Int,
        val locale: Locale,
        val display: Locale,
        val format: Locale,
    ) {
        fun toState(): Array<Any> = arrayOf(locales, index, locale, display, format)

        companion object {
            fun capture(): LocaleDefaults {
                val current = Locale.getDefault()
                val list = LocaleList.getDefault()
                val index = list.indexOf(current)
                val display = Locale.getDefault(Locale.Category.DISPLAY)
                val format = Locale.getDefault(Locale.Category.FORMAT)
                return if (index >= 0) LocaleDefaults(list, index, current, display, format)
                else LocaleDefaults(LocaleList(current), 0, current, display, format)
            }

            fun fromState(state: Array<*>?): LocaleDefaults? {
                val locales = state?.getOrNull(0) as? LocaleList ?: return null
                val index = (state.getOrNull(1) as? Int)?.takeIf { it in 0 until locales.size() } ?: return null
                val locale = state.getOrNull(2) as? Locale ?: return null
                val display = state.getOrNull(3) as? Locale ?: return null
                val format = state.getOrNull(4) as? Locale ?: return null
                return LocaleDefaults(locales, index, locale, display, format)
            }
        }
    }

    companion object {
        private val listSetter by lazy(::findListSetter)
        private val categorySetter = Locale::class.java.getMethod("setDefault", Locale.Category::class.java, Locale::class.java)

        @SuppressLint("SoonBlockedPrivateApi")
        private fun findListSetter(): Method? = try {
            // If Android blocks the indexed setter, the existing resource override still applies.
            LocaleList::class.java.getDeclaredMethod("setDefault", LocaleList::class.java, Int::class.javaPrimitiveType)
        } catch (_: ReflectiveOperationException) {
            null
        }

        fun restore(state: Array<*>) {
            val requested = LocaleDefaults.fromState(state) ?: return
            val setLocaleList = listSetter
            if (setLocaleList == null) LocaleList.setDefault(requested.locales)
            else setLocaleList.invoke(null, requested.locales, requested.index)
            if (Locale.getDefault() != requested.locale) Locale.setDefault(requested.locale)
            Locale.setDefault(Locale.Category.DISPLAY, requested.display)
            Locale.setDefault(Locale.Category.FORMAT, requested.format)
        }
    }
}

private inline fun <T> ThreadLocal<Boolean>.marked(block: () -> T): T {
    if (get() == true) return block()
    set(true)
    return try {
        block()
    } finally {
        remove()
    }
}
