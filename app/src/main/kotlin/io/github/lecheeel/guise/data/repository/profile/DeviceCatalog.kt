package io.github.lecheeel.guise.data.repository.profile

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.os.Build
import android.util.AtomicFile
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer

internal data class CatalogDevice(
    val id: Long,
    val retailBrand: String,
    val marketingName: String,
    val model: String,
    val codename: String,
) {
    fun identity(): PropertiesProfile = identity(
        PropertiesProfile(
            model = Build.MODEL,
            device = Build.DEVICE,
            brand = Build.BRAND,
            manufacturer = Build.MANUFACTURER,
            product = Build.PRODUCT,
            displayId = Build.DISPLAY,
            fingerprint = Build.FINGERPRINT,
            androidRelease = Build.VERSION.RELEASE,
            board = Build.BOARD,
            hardware = Build.HARDWARE,
            buildId = Build.ID,
        )
    )

    internal fun identity(local: PropertiesProfile): PropertiesProfile {
        val localMatch = local.takeIf { model == it.model && codename == it.device && retailBrand.equals(it.brand, ignoreCase = true) }
        val verifiedMaker = if (retailBrand == "Google" && googleAospModels[codename] == model) "Google" else null
        return PropertiesProfile(
            model = model,
            device = codename,
            brand = localMatch?.brand.knownBuildValue() ?: retailBrand,
            manufacturer = localMatch?.manufacturer.knownBuildValue() ?: verifiedMaker,
            product = localMatch?.product.knownBuildValue(),
            displayId = localMatch?.displayId.knownBuildValue(),
            fingerprint = localMatch?.fingerprint.knownBuildValue(),
            androidRelease = localMatch?.androidRelease.knownBuildValue(),
            board = localMatch?.board.knownBuildValue(),
            hardware = localMatch?.hardware.knownBuildValue(),
            buildId = localMatch?.buildId.knownBuildValue(),
        )
    }

    private companion object {
        // AOSP device makefiles identify the manufacturer. Their PRODUCT_BRAND is Android.
        val googleAospModels = mapOf(
            "oriole" to "Pixel 6",
            "panther" to "Pixel 7",
            "shiba" to "Pixel 8",
            "husky" to "Pixel 8 Pro",
            "akita" to "Pixel 8a",
            "tangorpro" to "Pixel Tablet",
        )
    }
}

private fun String?.knownBuildValue(): String? = this?.takeUnless { it.isBlank() || it == Build.UNKNOWN }

internal data class DeviceCatalogPage(val devices: List<CatalogDevice>, val hasMore: Boolean)

internal class DeviceCatalog(private val context: Context) {
    private val database by lazy(::openDatabase)
    private val retailBrands by lazy {
        database.rawQuery("SELECT DISTINCT retail_brand FROM devices ORDER BY retail_brand COLLATE NOCASE", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }

    suspend fun brands(): List<String> = withContext(Dispatchers.IO) { retailBrands }

    suspend fun lookup(id: Long): CatalogDevice? = withContext(Dispatchers.IO) {
        database.rawQuery("$SELECT FROM devices AS d WHERE d.id = ?", arrayOf(id.toString())).use { cursor ->
            if (cursor.moveToFirst()) cursor.catalogDevice() else null
        }
    }

    suspend fun search(brand: String?, query: String, page: Int): DeviceCatalogPage {
        val matches = getDevices(brand, query, page * PAGE_SIZE, PAGE_SIZE + 1, random = false)
        return DeviceCatalogPage(matches.take(PAGE_SIZE), matches.size > PAGE_SIZE)
    }

    suspend fun pick(brand: String?, query: String): CatalogDevice? =
        getDevices(brand, query, offset = 0, limit = 1, random = true).firstOrNull()

    private suspend fun getDevices(brand: String?, query: String, offset: Int, limit: Int, random: Boolean): List<CatalogDevice> =
        withContext(Dispatchers.IO) {
            val terms = terms(query)
            if (query.isNotBlank() && terms.isBlank()) return@withContext emptyList()
            val conditions = buildList {
                if (terms.isNotEmpty()) add("device_search MATCH ?")
                if (brand != null) add("d.retail_brand = ?")
            }
            val args = buildList {
                if (terms.isNotEmpty()) add(terms)
                if (brand != null) add(brand)
                if (terms.isNotEmpty() && !random) {
                    val queryText = Normalizer.normalize(query.trim(), Normalizer.Form.NFKC)
                    repeat(3) { add(queryText) }
                }
                add(limit.toString())
                add(offset.toString())
            }
            val sql = buildString {
                append("$SELECT FROM devices AS d")
                if (terms.isNotEmpty()) append(" JOIN device_search ON device_search.docid = d.id")
                if (conditions.isNotEmpty()) append(" WHERE ${conditions.joinToString(" AND ")}")
                append(" ORDER BY ")
                when {
                    random -> append("RANDOM()")
                    terms.isNotEmpty() -> append("""
                        CASE
                            WHEN d.model = ? COLLATE NOCASE OR d.codename = ? COLLATE NOCASE THEN 0
                            WHEN d.marketing_name = ? COLLATE NOCASE THEN 1 ELSE 2
                        END, d.id
                    """.trimIndent())
                    else -> append("d.id")
                }
                append(" LIMIT ? OFFSET ?")
            }
            database.rawQuery(sql, args.toTypedArray()).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.catalogDevice()) }
            }
        }

    private fun openDatabase(): SQLiteDatabase {
        val asset = checkNotNull(context.assets.list(DIRECTORY)).single { it.startsWith("catalog-v1-") && it.endsWith(".db") }
        val directory = File(context.cacheDir, DIRECTORY)
        check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
        val file = AtomicFile(File(directory, asset))

        fun unpack() {
            val output = file.startWrite()
            try {
                context.assets.open("$DIRECTORY/$asset").use { it.copyTo(output) }
                file.finishWrite(output)
            } catch (error: Throwable) {
                file.failWrite(output)
                throw error
            }
        }

        fun open() = SQLiteDatabase.openDatabase(file.baseFile.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        if (!file.baseFile.isFile) unpack()
        return try {
            open()
        } catch (_: SQLiteException) {
            unpack()
            open()
        }
    }

    private fun Cursor.catalogDevice() = CatalogDevice(getLong(0), getString(1), getString(2), getString(3), getString(4))

    companion object {
        const val PAGE_SIZE = 60
        private const val DIRECTORY = "device-catalog"
        private const val SELECT = "SELECT d.id, d.retail_brand, d.marketing_name, d.model, d.codename"
        private val token = Regex("[\\p{L}\\p{N}]+")

        internal fun terms(query: String): String = token.findAll(Normalizer.normalize(query, Normalizer.Form.NFKC))
            .joinToString(" ") { "\"${it.value}*\"" }
    }
}
