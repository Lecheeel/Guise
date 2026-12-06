package io.github.lecheeel.guise.hook.profile

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ScopeMode {
    @SerialName("allowlist") ALLOWLIST,
    @SerialName("blocklist") BLOCKLIST,
}

@Serializable
data class AppScope(
    val mode: ScopeMode = ScopeMode.ALLOWLIST,
    val allowlist: Set<String>? = null,
    val blocklist: Set<String> = emptySet(),
) {
    companion object {
        fun supports(packageName: String): Boolean = packageName !in excludedPackages

        private val excludedPackages = DeviceServiceScope.packages + setOf(
            "android", "io.github.lecheeel.guise", "io.github.lecheeel.guise.debug"
        )
    }
}

@Serializable
data class ModuleConfiguration(
    val profile: HookProfiles = HookProfiles.Empty,
    val scope: AppScope = AppScope(),
    val overrides: Map<String, HookProfiles> = emptyMap(),
    val device: DeviceProfile = DeviceProfile(),
    val environmentReplay: EnvironmentReplay? = null,
    val virtualCamera: VirtualCameraSession? = null,
) {
    // With no explicit allowlist, old per-app profiles retain their original scope.
    val allowedPackages: Set<String> get() = scope.allowlist ?: overrides.keys
    val activeDeviceProfile: HookProfiles get() = environmentReplay?.profile ?: device.active

    fun matches(packageName: String): Boolean = scope.matches(packageName, overrides.keys)

    fun overrideFor(packageName: String): HookProfiles =
        (overrides[packageName] ?: HookProfiles.Empty).copy(packageName = packageName)

    private fun profileInScope(packageName: String): HookProfiles = scope.profileInScope(packageName, profile, overrides)

    fun effectiveProfile(packageName: String): HookProfiles =
        (if (environmentReplay == null) scope.effectiveAppProfile(packageName, profile, overrides, device.active)
        else HookProfiles.Empty).copy(packageName = packageName)

    fun hasEffectiveProfile(packageName: String): Boolean = environmentReplay == null && hasConfiguredProfile(packageName)

    fun hasConfiguredProfile(packageName: String): Boolean = matches(packageName) &&
        (profileInScope(packageName).isAvailable || device.active.hasIdentifierOverrides)

    fun cameraFor(packageName: String): VirtualCameraSession? = virtualCamera?.takeIf { it.packageName == packageName }
}

private fun AppScope.matches(packageName: String, overridePackages: Set<String>): Boolean =
    AppScope.supports(packageName) && when (mode) {
        ScopeMode.ALLOWLIST -> packageName in (allowlist ?: overridePackages)
        ScopeMode.BLOCKLIST -> packageName !in blocklist
    }

internal fun AppScope.profileInScope(packageName: String, shared: HookProfiles, overrides: Map<String, HookProfiles>): HookProfiles =
    if (matches(packageName, overrides.keys)) overrides[packageName] ?: shared else HookProfiles.Empty

internal fun AppScope.effectiveAppProfile(
    packageName: String,
    shared: HookProfiles,
    overrides: Map<String, HookProfiles>,
    device: HookProfiles,
): HookProfiles {
    if (!matches(packageName, overrides.keys)) return HookProfiles.Empty
    val profile = overrides[packageName] ?: shared
    return if (device.hasIdentifierOverrides) profile.withDeviceIdentifierFallbacks(device) else profile
}

private fun HookProfiles.withDeviceIdentifierFallbacks(device: HookProfiles): HookProfiles = copy(
    imei = imei ?: device.imei,
    meid = meid ?: device.meid,
    imsi = imsi ?: device.imsi,
    iccid = iccid ?: device.iccid,
    ssaid = ssaid ?: device.ssaid,
    gaid = gaid ?: device.gaid,
    oaid = oaid ?: device.oaid,
    msaAaid = msaAaid ?: device.msaAaid,
    serialNumber = serialNumber ?: device.serialNumber,
    wifiMac = wifiMac ?: device.wifiMac,
    bluetoothMac = bluetoothMac ?: device.bluetoothMac,
)

internal fun HookProfiles.identifierProfile(): HookProfiles = HookProfiles(
    imei = imei,
    meid = meid,
    imsi = imsi,
    iccid = iccid,
    ssaid = ssaid,
    gaid = gaid,
    oaid = oaid,
    msaAaid = msaAaid,
    serialNumber = serialNumber,
    wifiMac = wifiMac,
    bluetoothMac = bluetoothMac,
)

@Serializable
data class DeviceProfile(
    val enabled: Boolean = false,
    val profile: HookProfiles = HookProfiles.Empty,
) {
    val active: HookProfiles get() = if (enabled) profile else HookProfiles.Empty
}
