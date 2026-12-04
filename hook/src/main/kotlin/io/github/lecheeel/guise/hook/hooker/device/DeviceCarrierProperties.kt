package io.github.lecheeel.guise.hook.hooker.device

import android.content.Context
import android.provider.Settings
import android.util.AtomicFile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

/** A write-ahead journal for boot-scoped telephony properties. */
internal class DeviceCarrierProperties(private val runtime: HookRuntime, private val modulePackage: String) {
    private val properties = runtime.findClass("android.sysprop.TelephonyProperties")
    private val fields = mapOf<String, (HookProfiles) -> String?>(
        "icc_operator_numeric" to { it.simOperator },
        "icc_operator_alpha" to { it.simOperatorName },
        "icc_operator_iso_country" to { it.simCountryIso?.lowercase(Locale.ROOT) },
        "operator_numeric" to { it.networkOperator ?: it.simOperator },
        "operator_alpha" to { it.networkOperatorName },
        "operator_iso_country" to { it.networkCountryIso?.lowercase(Locale.ROOT) },
    )
    private var journal: Journal? = null
    private var lastFailure: String? = null

    fun reconcile(context: Context, profile: HookProfiles): Boolean {
        val type = properties ?: return false
        return try {
            val store = journal ?: Journal(context).also { journal = it }
            var active = false
            for ((name, select) in fields) {
                val desired = select(profile)
                if (desired != null) active = true
                val entry = store.entries[name]
                if (desired == null && entry == null) continue
                val getter = type.getMethod(name)
                val setter = type.getMethod(name, List::class.java)
                @Suppress("UNCHECKED_CAST")
                val current = getter.invoke(null) as List<String?>
                val owned = entry?.owner(current)
                val original = owned?.restore(current) ?: current
                if (desired == null) {
                    if (original != current) setter.invoke(null, original)
                    store.put(name, null)
                } else if (desired != current.firstOrNull().orEmpty() || owned?.applied != desired || entry.pending != null) {
                    val updated = listOf(desired.ifEmpty { null }) + original.drop(1)
                    if (updated == original) {
                        store.put(name, null)
                        continue
                    }
                    val overlay = CarrierPropertyOverlay.create(original, desired)
                    store.put(name, CarrierPropertyEntry(owned, overlay))
                    if (updated != current) setter.invoke(null, updated)
                    store.put(name, CarrierPropertyEntry(overlay))
                }
            }
            lastFailure = null
            active
        } catch (error: Exception) {
            val failure = error.cause?.javaClass?.name ?: error.javaClass.name
            if (failure != lastFailure) runtime.warn("Device carrier properties unavailable", error)
            lastFailure = failure
            true
        }
    }

    @Serializable
    private data class State(val boot: Int, val entries: Map<String, CarrierPropertyEntry> = emptyMap())

    private inner class Journal(context: Context) {
        private val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            .also { check(it >= 0) }
        private val file = AtomicFile(File(context.createDeviceProtectedStorageContext().noBackupFilesDir,
            "guise-$modulePackage-carrier.json"))
        private var state = try {
            file.openRead().bufferedReader().use { reader ->
                Json.decodeFromString<State>(reader.readText())
                    .takeIf { it.boot == boot && it.entries.keys.all(fields::containsKey) }
                    ?: State(boot)
            }
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists()) throw error
            State(boot)
        }

        val entries get() = state.entries

        fun put(name: String, overlay: CarrierPropertyEntry?) {
            val next = state.copy(entries = if (overlay == null) state.entries - name else state.entries + (name to overlay))
            if (next == state) return
            val bytes = Json.encodeToString(State.serializer(), next).toByteArray()
            val output = file.startWrite()
            try {
                output.write(bytes)
                file.finishWrite(output)
                state = next
            } catch (error: Exception) {
                file.failWrite(output)
                throw error
            }
        }
    }
}
