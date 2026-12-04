package io.github.lecheeel.guise.data.repository.profile

import android.content.res.AssetManager
import io.github.lecheeel.guise.util.asciiDecimalDigits
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

private val phonePattern = Regex("[0-9]{6,15}|\\+[1-9][0-9]{5,14}")

internal fun normalizePhoneNumber(value: String): String =
    value.trim().filterNot { it in " -()" }.asciiDecimalDigits()

internal fun isPhoneNumber(value: String): Boolean = phonePattern.matches(normalizePhoneNumber(value))

@Serializable
internal data class PhoneRegion(
    val iso: String,
    val callingCode: String,
    val example: String,
    val pattern: String,
    val kind: String,
) {
    private val nationalPattern by lazy { Regex(pattern) }

    fun generate(random: Random = Random.Default): String? {
        // Use reserved ranges where available, with the regional area code in the NANP.
        when (iso) {
            "US", "CA" -> return "+1${example.take(3)}555${random.nextInt(100, 200).toString().padStart(4, '0')}"
            "GB" -> return "+447700900${random.nextInt(1000).toString().padStart(3, '0')}"
        }
        if (!nationalPattern.matches(example)) return null
        // Preserve the allocation prefix of the template and try a different subscriber number.
        val suffixLength = (example.length - 3).coerceIn(1, 4)
        val prefix = example.dropLast(suffixLength)
        repeat(128) {
            val candidate = prefix + buildString {
                repeat(suffixLength) { append(random.nextInt(10)) }
            }
            if (candidate != example && nationalPattern.matches(candidate)) return "+$callingCode$candidate"
        }
        return "+$callingCode$example"
    }
}

internal data class CarrierNumberOptions(
    val region: PhoneRegion? = null,
    val cities: Map<String, List<String>> = emptyMap(),
) {
    fun cityFor(number: String): String? {
        val normalized = normalizePhoneNumber(number)
        val national = normalized.removePrefix("+86")
        if (national.length != 11) return null
        val prefix = national.take(7)
        return cities.entries.firstOrNull { prefix in it.value }?.key
    }

    fun generate(city: String?, random: Random = Random.Default): String? {
        val prefixes = cities[city]
        if (prefixes != null) {
            return "+86${prefixes.random(random)}${random.nextInt(10_000).toString().padStart(4, '0')}"
        }
        return region?.generate(random)
    }
}

internal fun loadCarrierNumberOptions(assets: AssetManager, country: String?, plmn: String?): CarrierNumberOptions {
    if (country == null) return CarrierNumberOptions()
    if (country.equals("cn", ignoreCase = true)) {
        val operator = chinaOperator(plmn) ?: return CarrierNumberOptions()
        // AAPT expands .gz assets and removes the suffix when packaging them.
        val cities = assets.open("carrier/cn-mobile-cities.tsv").bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val (city, carrier, prefix) = line.split('|', limit = 3)
                if (carrier == operator) city to prefix else null
            }.groupBy({ it.first }, { it.second })
        }
        return CarrierNumberOptions(cities = cities.toSortedMap())
    }
    val region = assets.open("carrier/phone-regions.json").bufferedReader().use {
        Json.decodeFromString<List<PhoneRegion>>(it.readText())
    }.firstOrNull { it.iso.equals(country, ignoreCase = true) }
    return CarrierNumberOptions(region = region)
}

internal fun chinaOperator(plmn: String?): String? = when (plmn) {
    "46000", "46002", "46004", "46007", "46008" -> "CMCC"
    "46001", "46006", "46009" -> "CUCC"
    "46003", "46005", "46011" -> "CTCC"
    "46015" -> "CBN"
    else -> null
}
