package io.github.lecheeel.guise.data.repository.profile

import android.content.res.AssetManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.text.Normalizer
import java.util.Locale

internal class CarrierCatalog private constructor(val presets: List<CarrierPreset>) {
    private val byCountry = presets.groupBy(CarrierPreset::country)
    private val byPlmn = presets.groupBy(CarrierPreset::plmn)
    val countries: Set<String> get() = byCountry.keys

    fun presetsFor(country: String?): List<CarrierPreset> =
        if (country == null) presets else byCountry[country].orEmpty()

    fun countryFor(plmn: String?): String? = byPlmn[plmn]?.singleOrNull()?.country

    companion object {
        val Curated = CarrierCatalog(carrierPresets)
        private var loaded: CarrierCatalog? = null

        suspend fun load(assets: AssetManager): CarrierCatalog = withContext(Dispatchers.IO) {
            synchronized(this@Companion) {
                loaded ?: (try {
                    assets.open("carrier/operators.json").bufferedReader().use { fromJson(it.readText()) }
                } catch (error: IOException) {
                    Log.w("GuiseCarrier", "Could not open the carrier catalog", error)
                    Curated
                } catch (error: IllegalArgumentException) {
                    Log.w("GuiseCarrier", "Could not read the carrier catalog", error)
                    Curated
                }).also { loaded = it }
            }
        }

        internal fun fromJson(source: String): CarrierCatalog {
            val rows = Json.decodeFromString<List<Operator>>(source)
            require(rows.isNotEmpty())
            val catalog = rows.map { CarrierPreset(it.country, it.plmn, it.name) }
            return CarrierCatalog((carrierPresets + catalog).distinctBy { it.country to it.plmn })
        }
    }

    @Serializable
    private data class Operator(val country: String, val plmn: String, val name: String)
}

private val combiningMarks = Regex("\\p{M}+")
private val plmnQuery = Regex("[0-9][0-9 /-]*")

internal fun String.carrierSearchKey(): String =
    Normalizer.normalize(trim().lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(combiningMarks, "")

internal fun String.carrierPlmnSearchKey(): String? =
    trim().takeIf(plmnQuery::matches)?.filter(Char::isDigit)
