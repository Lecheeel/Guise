package io.github.lecheeel.guise.hook.hooker

import android.content.res.Configuration
import android.content.res.FontScaleConverter
import android.os.Build
import android.os.LocaleList
import android.util.DisplayMetrics
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.lang.reflect.Method
import java.util.Locale

internal class ResourceConfigurationHooker(
    private val runtime: HookRuntime,
    private val profile: HookProfiles,
    private val locale: Locale?,
    private val localeHooker: LocaleHooker?,
) {
    fun install() {
        val densityDpi = profile.densityDpi?.takeIf { it > 0 }
        val fontScale = profile.fontScale?.takeIf { it.isFinite() && it > 0f }
        val display = if (densityDpi != null || fontScale != null) {
            DisplayConfiguration(densityDpi, fontScale, fontScale?.let(::fontConverterOverride))
        } else null
        val nightMode = profile.nightMode?.let { if (it) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO }
        if (locale == null && nightMode == null && display == null) return

        val locales = locale?.let { LocaleList(it) }
        resourceGetter("getConfiguration", Configuration::class.java)?.let { method ->
            runtime.after(method) { original, _ ->
                val configuration = original as? Configuration ?: return@after original
                val adjustedLocales = locales?.takeUnless { localeHooker?.isReadingPlatformLocale == true }
                val changeLocale = adjustedLocales != null && adjustedLocales != configuration.locales
                val changeNight = nightMode != null && nightMode != (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                if (!changeLocale && !changeNight && display?.changes(configuration) != true) return@after configuration
                Configuration(configuration).apply {
                    if (changeLocale) setLocales(adjustedLocales)
                    if (changeNight) uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or checkNotNull(nightMode)
                    display?.apply(this)
                }
            }
        }
        if (display == null) return

        resourceGetter("getDisplayMetrics", DisplayMetrics::class.java)?.let { method ->
            runtime.after(method) { original, _ -> (original as? DisplayMetrics)?.let(display::copyMetrics) ?: original }
        }
        runtime.methods("android.view.Display", "getMetrics", "getRealMetrics").filter {
            it.parameterTypes.contentEquals(arrayOf(DisplayMetrics::class.java)) && it.returnType == Void.TYPE
        }.forEach { method ->
            runtime.after(method) { original, chain ->
                (chain.args.firstOrNull() as? DisplayMetrics)?.let(display::applyMetrics)
                original
            }
        }
    }

    private fun resourceGetter(name: String, result: Class<*>): Method? =
        sequenceOf("android.content.res.ResourcesImpl", "android.content.res.Resources")
            .flatMap { runtime.methods(it, name).asSequence() }
            .firstOrNull { it.parameterCount == 0 && it.returnType == result }

    private fun fontConverterOverride(scale: Float): ((DisplayMetrics) -> Unit)? {
        if (Build.VERSION.SDK_INT < 34) return null
        return runCatching {
            val field = DisplayMetrics::class.java.getField("fontScaleConverter")
            val converter = if (Build.VERSION.SDK_INT >= 35) {
                FontScaleConverter.forScale(scale)
            } else {
                checkNotNull(runtime.findClass("android.content.res.FontScaleConverterFactory"))
                    .getMethod("forScale", Float::class.javaPrimitiveType).invoke(null, scale)
            }
            val override: (DisplayMetrics) -> Unit = { metrics -> field.set(metrics, converter) }
            override
        }.onFailure { runtime.warn("Cannot configure Android's nonlinear font scaling", it) }.getOrNull()
    }
}
