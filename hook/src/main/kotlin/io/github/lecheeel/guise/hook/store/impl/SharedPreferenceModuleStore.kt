package io.github.lecheeel.guise.hook.store.impl

import android.content.Context
import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

object SharedPreferenceModuleStore {
    const val NAME = "guise.hook.profiles"
    private const val CONFIGURATION_KEY = "@configuration"
    private val lock = Any()

    /** Local storage remains the source of truth when the framework service is unavailable. */
    class Hooker(context: Context) : ModuleStore.Hooker() {
        private val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        private val state = MutableStateFlow(read(prefs))
        override val configuration = state.asStateFlow()

        override val configuredPackages: Set<String>
            get() = state.value.overrides.keys

        override fun set(profiles: HookProfiles) = updateConfiguration { configuration ->
            val packageName = requireNotNull(profiles.packageName)
            val overrides = if (profiles.isAvailable) {
                configuration.overrides + (packageName to profiles.copy(packageName = null))
            } else {
                configuration.overrides - packageName
            }
            configuration.copy(overrides = overrides)
        }

        override fun setDefaultProfile(profile: HookProfiles) = updateConfiguration {
            it.copy(profile = profile.copy(packageName = null))
        }

        override fun setAppScope(scope: AppScope) = updateConfiguration { it.copy(scope = scope) }

        override fun setDeviceProfile(device: DeviceProfile) = updateConfiguration {
            it.copy(device = device.copy(profile = device.profile.copy(packageName = null)))
        }

        override fun updateConfiguration(transform: (ModuleConfiguration) -> ModuleConfiguration) = synchronized(lock) {
            val updated = transform(read(prefs))
            val json = Json.encodeToString(updated)
            check(prefs.edit().clear().putString(CONFIGURATION_KEY, json).commit()) { "Could not save configuration" }
            state.value = updated
            ModuleStatus.service?.let { writeRemote(it, json) }
            Unit
        }

        fun syncTo(service: XposedService) = synchronized(lock) {
            writeRemote(service, Json.encodeToString(read(prefs)))
        }

        override fun get(packageName: String) = state.value.overrideFor(packageName)
        override fun isEnabled(packageName: String) = state.value.effectiveProfile(packageName).isAvailable
    }

    class Hooked(private val prefs: SharedPreferences) : ModuleStore.Hooked() {
        override fun get(packageName: String) = read(prefs).effectiveProfile(packageName)
        override fun isEnabled(packageName: String) = get(packageName).isAvailable
    }

    internal fun configurationJson(prefs: SharedPreferences): String? =
        prefs.getString(CONFIGURATION_KEY, null)

    private fun read(prefs: SharedPreferences): ModuleConfiguration {
        val values = prefs.all
        if (CONFIGURATION_KEY in values) {
            return Json.decodeFromString<ModuleConfiguration>(values.getValue(CONFIGURATION_KEY) as String)
        }
        val overrides = values.mapNotNull { (packageName, value) ->
            val profile = (value as? String)?.let(HookProfiles.Companion::fromJsonStr)
            if (profile?.isAvailable == true) packageName to profile else null
        }.toMap()
        return ModuleConfiguration(overrides = overrides)
    }

    private fun writeRemote(service: XposedService, json: String) {
        val editor = service.getRemotePreferences(NAME).edit().clear().putString(CONFIGURATION_KEY, json)
        check(editor.commit()) { "Could not synchronize configuration to Xposed" }
    }
}
