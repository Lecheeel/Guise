package io.github.lecheeel.guise.hook.profile

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Each process deserializes the part of the published configuration it consumes. */
internal val runtimeConfigurationJson = Json { ignoreUnknownKeys = true }

@Serializable
internal data class AppRuntimeConfiguration(
    val profile: HookProfiles = HookProfiles.Empty,
    val scope: AppScope = AppScope(),
    val overrides: Map<String, HookProfiles> = emptyMap(),
    val device: DeviceProfile = DeviceProfile(),
) {
    fun forPackage(packageName: String): HookProfiles =
        scope.effectiveAppProfile(packageName, profile, overrides, device.active).copy(packageName = packageName)
}

@Serializable
internal data class DeviceRuntimeConfiguration(
    val device: DeviceProfile = DeviceProfile(),
    val environmentReplay: EnvironmentReplay? = null,
) {
    val activeDeviceProfile: HookProfiles get() = environmentReplay?.profile ?: device.active
}
