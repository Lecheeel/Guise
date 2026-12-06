package io.github.lecheeel.guise.hook.store

import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.StateFlow

abstract class ModuleStore {

    abstract fun get(packageName: String): HookProfiles
    abstract fun isEnabled(packageName: String): Boolean


    abstract class Hooked : ModuleStore()


    abstract class Hooker : ModuleStore() {

        abstract val configuration: StateFlow<ModuleConfiguration>
        abstract val configuredPackages: Set<String>
        open val cameraPreviewTarget: String? get() = null
        abstract fun set(profiles: HookProfiles)
        abstract fun setDefaultProfile(profile: HookProfiles)
        abstract fun setAppScope(scope: AppScope)
        abstract fun setDeviceProfile(device: DeviceProfile)
        abstract fun updateConfiguration(transform: (ModuleConfiguration) -> ModuleConfiguration)
        abstract fun setVirtualCamera(session: VirtualCameraSession?)
        abstract fun pendingAppReloads(): PendingAppReloads
        abstract fun synchronize(service: XposedService): PendingAppReloads
        abstract fun completeAppReloads(generation: Long, packages: Set<String>)
    }
}

data class PendingAppReloads(val generation: Long, val packages: Set<String>)
