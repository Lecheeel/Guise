package io.github.lecheeel.guise.hook

import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.util.Log
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationAudit
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationReply
import io.github.lecheeel.guise.hook.hooker.*
import io.github.lecheeel.guise.hook.hooker.camera.VirtualCameraHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceBatteryHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceBluetoothAddressHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceBluetoothHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceCellHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceGnssMeasurementsHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceProfileSource
import io.github.lecheeel.guise.hook.hooker.device.DeviceSerialHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceLocationHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceTelephonyHooker
import io.github.lecheeel.guise.hook.hooker.device.DeviceWifiHooker
import io.github.lecheeel.guise.hook.hooker.location.*
import io.github.lecheeel.guise.hook.profile.AppHookFeature
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.activeAppHooks
import io.github.lecheeel.guise.hook.profile.profileLocale
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.hook.util.HookRuntime
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

class HookEntry : XposedModule() {
    private var systemProcess = false
    private var processName = ""
    private var systemLoader: ClassLoader? = null
    private var profileSource: DeviceProfileSource? = null
    private var initialConfiguration: String? = null
    private var timezoneOverride: TimezoneHooker? = null
    private var localeOverride: LocaleHooker? = null
    private var inheritedLocaleState: Array<*>? = null
    private var virtualCamera: VirtualCameraHooker? = null
    private var screenshotHooker: ScreenshotHooker? = null
    private var inheritedScreenshotState: Array<*>? = null
    private var inheritedCameraState: Any? = null
    private var installationAudit: HookInstallationAudit? = null
    private val bluetoothHookers = ConcurrentHashMap<String, DeviceBluetoothHooker>()
    private val inheritedBluetoothStates = ConcurrentHashMap<String, String>()
    private val packageLoaders = ConcurrentHashMap<String, ClassLoader>()
    private val wifiServiceLoaders = ConcurrentHashMap.newKeySet<ClassLoader>()
    private val locationCallbacks = ConcurrentHashMap.newKeySet<Method>()
    private val staticFields = ConcurrentHashMap<Field, Array<Any?>>()
    private val previousHooks = ConcurrentHashMap<Executable, HookHandle>()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        systemProcess = param.isSystemServer
        processName = param.processName
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        systemLoader = param.classLoader
        installSystem(param.classLoader)
    }

    private fun installSystem(loader: ClassLoader) {
        val runtime = runtime(loader, DeviceServiceScope.SYSTEM)
        val source = deviceProfile(runtime)
        try {
            runCatching { DeviceSerialHooker(runtime, source).install() }
                .onFailure { runtime.warn("Device serial hook installation failed", it) }
            runCatching { DeviceBluetoothAddressHooker(runtime, source).install(systemServer = true) }
                .onFailure { runtime.warn("System Bluetooth address hook installation failed", it) }
            if (Build.VERSION.SDK_INT >= 31) installSystem(runtime, source)
        } finally {
            runtime.finishMethodLookup()
        }
        source.start()
    }

    @androidx.annotation.RequiresApi(31)
    private fun installSystem(runtime: HookRuntime, source: DeviceProfileSource) {
        runCatching { DeviceBatteryHooker(runtime, source, moduleApplicationInfo.packageName).install() }
            .onFailure { runtime.warn("Device battery hook installation failed", it) }
        runCatching { DeviceLocationHooker(runtime, source).installSystem() }
            .onFailure { runtime.warn("Device location hook installation failed", it) }
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { DeviceGnssMeasurementsHooker(runtime, source).install() }
                .onFailure { runtime.warn("Device GNSS measurements hook installation failed", it) }
        }
        runCatching { DeviceWifiHooker(runtime, source, wifiServiceLoaders).install() }
            .onFailure { runtime.warn("Device Wi-Fi hook installation failed", it) }
        runCatching { DeviceCellHooker(runtime, source).installSystem() }
            .onFailure { runtime.warn("Device cell callback hook installation failed", it) }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName == DeviceServiceScope.PHONE && Process.myUid() == 1001 &&
            processName == param.applicationInfo.processName
        ) {
            installPackage(param.packageName, param.classLoader)
        } else if (param.packageName in DeviceServiceScope.bluetoothPackages) {
            if (Build.VERSION.SDK_INT >= 34 && Process.myUid() == 1002 &&
                param.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                processName == param.applicationInfo.processName
            ) installPackage(param.packageName, param.classLoader)
        } else if (param.packageName in DeviceServiceScope.fusedPackages) {
            if (Build.VERSION.SDK_INT >= 31 && Process.myUid() == Process.SYSTEM_UID &&
                param.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 &&
                (systemProcess || processName == param.applicationInfo.processName)
            ) installPackage(param.packageName, param.classLoader)
        } else if (!systemProcess && param.isFirstPackage && AppScope.supports(param.packageName) &&
            param.packageName != moduleApplicationInfo.packageName
        ) {
            installPackage(param.packageName, param.classLoader)
        }
    }

    private fun installPackage(packageName: String, loader: ClassLoader, previousTimezone: TimezoneHooker? = null) {
        packageLoaders[packageName] = loader
        val runtime = runtime(loader, packageName)
        try {
            when (packageName) {
                DeviceServiceScope.PHONE -> installPhone(runtime)
                in DeviceServiceScope.bluetoothPackages -> {
                    val source = deviceProfile(runtime)
                    runCatching { DeviceBluetoothAddressHooker(runtime, source).install() }
                        .onFailure { runtime.warn("Device Bluetooth address hook installation failed", it) }
                    if (Build.VERSION.SDK_INT >= 34) installBluetooth(runtime)
                }
                in DeviceServiceScope.fusedPackages -> if (Build.VERSION.SDK_INT >= 31) installFusedLocation(runtime)
                else -> installApp(runtime, previousTimezone)
            }
        } finally {
            runtime.finishMethodLookup()
        }
    }

    @androidx.annotation.RequiresApi(34)
    private fun installBluetooth(runtime: HookRuntime) {
        val hooker = DeviceBluetoothHooker(runtime, deviceProfile(runtime), inheritedBluetoothStates.remove(runtime.packageName))
        runCatching { hooker.install() }
            .onSuccess { bluetoothHookers[runtime.packageName] = hooker }
            .onFailure { runtime.warn("Device Bluetooth scan hook installation failed", it) }
        deviceProfile(runtime).start()
    }

    private fun installPhone(runtime: HookRuntime) {
        val source = deviceProfile(runtime)
        runCatching { DeviceTelephonyHooker(runtime, source, moduleApplicationInfo.packageName).install() }
            .onFailure { runtime.warn("Device telephony hook installation failed", it) }
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching { DeviceCellHooker(runtime, source).installPhone() }
                .onFailure { runtime.warn("Device cell hook installation failed", it) }
        }
    }

    @androidx.annotation.RequiresApi(31)
    private fun installFusedLocation(runtime: HookRuntime) {
        val source = deviceProfile(runtime)
        runCatching { DeviceLocationHooker(runtime, source).installFused() }
            .onSuccess { installed -> if (installed) source.start() }
            .onFailure { runtime.warn("Device fused location hook installation failed", it) }
    }

    private fun installApp(runtime: HookRuntime, previousTimezone: TimezoneHooker?) {
        val configuration = runCatching {
            SharedPreferenceModuleStore.Hooked(getRemotePreferences(SharedPreferenceModuleStore.NAME))
                .forPackage(runtime.packageName)
        }.getOrElse {
            runtime.warn("Cannot load profiles for ${runtime.packageName}", it)
            return
        }
        runCatching {
            VirtualCameraHooker(
                runtime, configuration.camera, ::openRemoteFile, inheritedCameraState, configuration.prepareCameraPreview,
            )
                .also { virtualCamera = it }.install()
        }.onFailure { runtime.warn("Cannot install virtual camera hooks", it) }
        val profiles = configuration.profile
        val locale = profiles.language?.let(::profileLocale)
        profiles.activeAppHooks().forEach { feature ->
            runCatching {
                when (feature) {
                    AppHookFeature.PROPERTIES -> PropertiesHooker(runtime, profiles.properties, profiles.serialNumber).install()
                    AppHookFeature.DEVICE_IDENTIFIERS -> DeviceIdentifierHooker(runtime, profiles).install()
                    AppHookFeature.AD_IDENTIFIERS -> AdIdentifierHooker(runtime, profiles).install()
                    AppHookFeature.PACKAGE_VERSION -> PackageHooker(runtime, profiles).install()
                    AppHookFeature.LOCALE -> {
                        val hooker = LocaleHooker(runtime, inheritedLocaleState)
                        hooker.install(checkNotNull(locale))
                        localeOverride = hooker
                    }
                    AppHookFeature.RESOURCES -> ResourceConfigurationHooker(runtime, profiles, locale, localeOverride).install()
                    AppHookFeature.BATTERY -> BatteryHooker(runtime, checkNotNull(profiles.reportedBatteryLevel)).install()
                    AppHookFeature.LOCATION -> LocationHooker(runtime, profiles, locationCallbacks).install()
                    AppHookFeature.CELLS -> CellHooker(runtime, profiles).install()
                    AppHookFeature.SECURE_SETTINGS -> SettingsSecureHooker(runtime, profiles).install()
                    AppHookFeature.TIMEZONE -> {
                        val timezone = previousTimezone ?: timezoneOverride ?: TimezoneHooker(this)
                        timezone.install(runtime, checkNotNull(profiles.timezone))
                        timezoneOverride = timezone
                    }
                    AppHookFeature.NETWORK -> NetworkHooker(runtime, profiles).install()
                    AppHookFeature.CARRIER -> CarrierHooker(runtime, profiles).install()
                    AppHookFeature.WIFI -> WifiHooker(runtime, profiles).install()
                    AppHookFeature.PERSONAL_QUERIES -> PersonalQueryHooker(runtime, profiles).install()
                    AppHookFeature.SCREENSHOTS -> {
                        val screenshotState = inheritedScreenshotState?.map { it }?.toTypedArray()
                        ScreenshotHooker(runtime, checkNotNull(profiles.allowScreenshots), screenshotState)
                            .also { hooker ->
                                hooker.install()
                                screenshotHooker = hooker
                                inheritedScreenshotState = null
                            }
                    }
                }
            }.onFailure { runtime.warn("Cannot install $feature hooks", it) }
        }
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        if (profileSource?.stopForReload() == false) return false
        virtualCamera?.let { camera ->
            val nextSession = runCatching {
                SharedPreferenceModuleStore.cameraSession(getRemotePreferences(SharedPreferenceModuleStore.NAME))
            }.getOrNull()
            camera.prepareForReload(nextSession)
        }
        val bluetoothStates = HashMap<String, String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            bluetoothHookers.forEach { (packageName, hooker) ->
                hooker.trackingStateForReload()?.let { bluetoothStates[packageName] = it }
            }
        }
        // Only platform classes and plain values may cross the module classloader boundary.
        param.setSavedInstanceState(arrayOf(
            systemLoader, HashMap(packageLoaders), wifiServiceLoaders.toTypedArray(),
            locationCallbacks.toTypedArray(), HashMap(staticFields), profileSource?.configurationJson,
            timezoneOverride?.state, virtualCamera?.reloadState, bluetoothStates, screenshotHooker?.reloadState,
            localeOverride?.reloadState,
        ))
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        val receiver = runCatching { param.extras?.getBinder(HookInstallationReply.EXTRA_REPLY) }.getOrNull()
        val audit = receiver?.let { HookInstallationAudit() }
        installationAudit = audit
        try {
            reloadFromState(param)
        } finally {
            installationAudit = null
            if (receiver != null && audit != null) {
                val report = audit.finish().copy(camera = runCatching { virtualCamera?.outputReport() }.getOrNull())
                runCatching { HookInstallationReply.send(receiver, report) }
                    .onFailure { log(Log.WARN, "GuiseHook", "Cannot send the Hook installation report", it) }
            }
        }
    }

    private fun reloadFromState(param: HotReloadedParam) {
        onModuleLoaded(param)
        val saved = param.savedInstanceState as? Array<*>
        systemLoader = saved?.getOrNull(0) as? ClassLoader
        val packages = saved?.getOrNull(1) as? Map<*, *>
        (saved?.getOrNull(2) as? Array<*>)?.filterIsInstance<ClassLoader>()?.let(wifiServiceLoaders::addAll)
        (saved?.getOrNull(3) as? Array<*>)?.filterIsInstance<Method>()?.let(locationCallbacks::addAll)
        initialConfiguration = saved?.getOrNull(5) as? String
        inheritedCameraState = saved?.getOrNull(7)
        (saved?.getOrNull(8) as? Map<*, *>)?.forEach { (packageName, state) ->
            if (packageName is String && state is String) inheritedBluetoothStates[packageName] = state
        }
        inheritedScreenshotState = saved?.getOrNull(9) as? Array<*>
        inheritedLocaleState = saved?.getOrNull(10) as? Array<*>
        val inheritedFields = (saved?.getOrNull(4) as? Map<*, *>)?.entries.orEmpty().mapNotNull { (key, record) ->
            val field = key as? Field ?: return@mapNotNull null
            val values = (record as? Array<*>)?.takeIf { it.size == 2 } ?: return@mapNotNull null
            field to arrayOf(values[0], values[1])
        }
        inheritedFields.forEach { (field, previous) -> staticFields[field] = previous }
        @Suppress("UNCHECKED_CAST")
        val previousTimezone = (saved?.getOrNull(6) as? Array<TimeZone?>)?.let { TimezoneHooker(this, it) }
        for (handle in param.oldHookHandles) {
            val executable = handle.executable
            if (executable.declaringClass == TimeZone::class.java &&
                (executable.name == "getDefault" || executable.name == "getDefaultRef")
            ) {
                // Read the actual process default when upgrading from the old getter hooks.
                handle.unhook()
            } else {
                previousHooks.put(executable, handle)?.unhook()
            }
        }
        try {
            if (systemProcess) installSystem(systemLoader ?: ClassLoader.getSystemClassLoader())
            packages?.forEach { (name, loader) ->
                if (name is String && loader is ClassLoader) installPackage(name, loader, previousTimezone)
            }
        } finally {
            if (timezoneOverride == null && previousTimezone != null) {
                runCatching { previousTimezone.restore() }
                    .onFailure { logReloadWarning("Could not restore the process time zone", it) }
            }
            // Installation replaces records for fields it still owns. Restore only retired fields.
            inheritedFields.forEach { (field, previous) ->
                if (staticFields.remove(field, previous)) {
                    runCatching {
                        if (field.get(null) == previous[1]) field.set(null, previous[0])
                    }.onFailure { logReloadWarning("Could not restore ${field.name}", it) }
                }
            }
            previousHooks.forEach { (method, handle) ->
                if (previousHooks.remove(method, handle)) {
                    runCatching { handle.unhook() }
                        .onFailure { logReloadWarning("Could not remove $method", it) }
                }
            }
            if (localeOverride == null) {
                inheritedLocaleState?.let { state ->
                    runCatching { LocaleHooker.restore(state) }
                    .onFailure { logReloadWarning("Could not restore the process locale", it) }
                }
            }
            inheritedLocaleState = null
            inheritedScreenshotState?.let(ScreenshotHooker::restoreState)
            inheritedScreenshotState = null
            initialConfiguration = null
            inheritedCameraState = null
        }
        log(Log.INFO, "GuiseHook", "Hot reloaded Guise in $processName (PID ${Process.myPid()})")
    }

    private fun logReloadWarning(message: String, error: Throwable) {
        installationAudit?.warning()
        log(Log.WARN, "GuiseHook", message, error)
    }

    private fun runtime(loader: ClassLoader, name: String) =
        HookRuntime(this, loader, name, previousHooks, staticFields, installationAudit)

    private fun deviceProfile(runtime: HookRuntime) = profileSource ?: DeviceProfileSource(runtime, initialConfiguration) {
        getRemotePreferences(SharedPreferenceModuleStore.NAME)
    }.also { profileSource = it }
}
