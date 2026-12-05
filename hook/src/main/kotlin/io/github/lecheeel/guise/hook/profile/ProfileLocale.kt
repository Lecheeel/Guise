package io.github.lecheeel.guise.hook.profile

import java.util.Locale

@Suppress("DEPRECATION")
internal fun profileLocale(value: String): Locale {
    val tag = value.trim()
    val marker = tag.indexOf("_#")
    if (marker < 0) return Locale.forLanguageTag(tag.replace("__", "_").replace('_', '-'))

    // Earlier profiles saved Locale.toString(), which places script and extensions after "_#".
    val parts = tag.substring(0, marker).split('_', limit = 3)
    val legacy = Locale(parts[0], parts.getOrElse(1) { "" }, parts.getOrElse(2) { "" })
    val tail = tag.substring(marker + 2)
    val prefix = tail.substringBefore('_')
    val script = prefix.takeIf { it.length == 4 && it.all { letter -> letter in 'A'..'Z' || letter in 'a'..'z' } }
    val extensions = if (script == null) tail else tail.substringAfter('_', "")
    return runCatching {
        Locale.Builder().setLanguageTag(legacy.toLanguageTag()).apply {
            script?.let(::setScript)
            if (extensions.isNotEmpty()) {
                val parsed = Locale.forLanguageTag("und-$extensions")
                parsed.extensionKeys.forEach { key -> setExtension(key, parsed.getExtension(key)) }
            }
        }.build()
    }.getOrElse { Locale.forLanguageTag(tag.replace('_', '-')) }
}
