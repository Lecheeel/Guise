package io.github.lecheeel.guise.hook

import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.util.Log
import io.github.lecheeel.guise.hook.hooker.*
import io.github.lecheeel.guise.hook.hooker.device.DeviceCellHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceProfileSource
import io.github.lecheeel.guise.hook.hooker.device.DeviceLocationHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceTelephonyHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceWifiHooker
import io.github.lecheeel.guise.hook.hooker.location.*
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.hook.util.HookRuntime
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

class HookEntry : XposedModule() {
    private var systemProcess = false
    private var processName = ""
    private var systemProfile: DeviceProfileSource? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        systemProcess = param.isSystemServer
        processName = param.processName
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        if (Build.VERSION.SDK_INT < 31) return
        val runtime = HookRuntime(this, param.classLoader, DeviceServiceScope.SYSTEM)
        val source = deviceProfile(runtime).also { systemProfile = it }
        runCatching { DeviceLocationHooker(runtime, source).installSystem() }
            .onFailure { runtime.warn("Device location hook installation failed", it) }
        runCatching { DeviceWifiHooker(runtime, source).install() }
            .onFailure { runtime.warn("Device Wi-Fi hook installation failed", it) }
        runCatching { DeviceCellHooker(runtime, source).installSystem() }
            .onFailure { runtime.warn("Device cell callback hook installation failed", it) }
        source.start()
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName == DeviceServiceScope.PHONE && Process.myUid() == 1001 &&
            processName == param.applicationInfo.processName
        ) {
            val runtime = HookRuntime(this, param.classLoader, param.packageName)
            val source = deviceProfile(runtime)
            runCatching { DeviceTelephonyHooker(runtime, source, moduleApplicationInfo.packageName).install() }
                .onFailure { runtime.warn("Device telephony hook installation failed", it) }
            if (Build.VERSION.SDK_INT >= 30) {
                runCatching { DeviceCellHooker(runtime, source).installPhone() }
                    .onFailure { runtime.warn("Device cell hook installation failed", it) }
            }
            return
        }
        if (param.packageName in DeviceServiceScope.fusedPackages) {
            installFusedLocation(param)
            return
        }
        if (systemProcess || !param.isFirstPackage || !AppScope.supports(param.packageName) ||
            param.packageName == moduleApplicationInfo.packageName) return
        val profiles = runCatching {
            SharedPreferenceModuleStore.Hooked(getRemotePreferences(SharedPreferenceModuleStore.NAME)).get(param.packageName)
        }.getOrElse {
            log(Log.ERROR, "GuiseHook", "Cannot load profiles for ${param.packageName}", it)
            return
        }
        if (!profiles.isAvailable) return
        val runtime = HookRuntime(this, param.classLoader, param.packageName)
        listOf<() -> Unit>(
            { PropertiesHooker(runtime, profiles.properties).install() },
            { PackageHooker(runtime, profiles).install() },
            { ResourceConfigurationHooker(runtime, profiles).install() },
            { LocationHooker(runtime, profiles).install() },
            { CellHooker(runtime, profiles).install() },
            { SettingsSecureHooker(runtime, profiles).install() },
            { TimezoneHooker(runtime, profiles).install() },
            { NetworkHooker(runtime, profiles).install() },
            { CarrierHooker(runtime, profiles).install() },
            { WifiHooker(runtime, profiles).install() },
        ).forEach { install ->
            runCatching(install).onFailure { runtime.warn("Hook installation failed", it) }
        }
    }

    private fun installFusedLocation(param: PackageReadyParam) {
        if (Build.VERSION.SDK_INT < 31 || Process.myUid() != Process.SYSTEM_UID ||
            param.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 ||
            (!systemProcess && processName != param.applicationInfo.processName)
        ) return
        val runtime = HookRuntime(this, param.classLoader, param.packageName)
        val sharedProfile = systemProfile
        val source = sharedProfile ?: deviceProfile(runtime)
        runCatching { DeviceLocationHooker(runtime, source).installFused() }
            .onSuccess { installed -> if (installed && sharedProfile == null) source.start() }
            .onFailure { runtime.warn("Device fused location hook installation failed", it) }
    }

    private fun deviceProfile(runtime: HookRuntime) = DeviceProfileSource(runtime) {
        getRemotePreferences(SharedPreferenceModuleStore.NAME)
    }
}
