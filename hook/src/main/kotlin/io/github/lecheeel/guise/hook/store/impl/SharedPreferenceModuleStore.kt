package io.github.lecheeel.guise.hook.store.impl

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import io.github.lecheeel.guise.hook.profile.AppRuntimeConfiguration
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.lecheeel.guise.hook.profile.changedApprovedAppProfiles
import io.github.lecheeel.guise.hook.profile.identifierProfile
import io.github.lecheeel.guise.hook.profile.runtimeConfigurationJson
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.PendingAppReloads
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.util.UUID

object SharedPreferenceModuleStore {
    const val NAME = "guise.hook.profiles"
    const val FRAMEWORK_STATE = "guise.framework"
    private const val CONFIGURATION_KEY = "@configuration"
    private const val DEVICE_REVISION = "@device_revision"
    private const val APP_REPLAY = "@app_replay"
    private const val APP_CAMERA = "@app_camera"
    private const val APP_CAMERA_PREVIEW = "@app_camera_preview"
    private const val RELOAD_GENERATION = "app_reload_generation"
    private const val RELOAD_PACKAGES = "app_reload_packages"
    private const val VIRTUAL_CAMERA = "virtual_camera"
    private val lock = Any()

    /** Local storage remains the source of truth when the framework service is unavailable. */
    class Hooker(context: Context) : ModuleStore.Hooker() {
        private val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        private val frameworkPrefs by lazy { context.getSharedPreferences(FRAMEWORK_STATE, Context.MODE_PRIVATE) }
        private val cameraPrefs by lazy {
            context.getSharedPreferences(VirtualCameraSession.SELECTION_PREFERENCES, Context.MODE_PRIVATE)
        }
        private val state = MutableStateFlow(read(prefs).copy(virtualCamera = frameworkPrefs.getString(VIRTUAL_CAMERA, null)
            ?.let { Json.decodeFromString<VirtualCameraSession>(it) }))
        override val configuration = state.asStateFlow()

        override val configuredPackages: Set<String>
            get() = state.value.overrides.keys

        override val cameraPreviewTarget: String?
            get() = if (cameraPrefs.getBoolean(VirtualCameraSession.SYSTEM_BACKEND, false)) null
                else cameraPrefs.getString(VirtualCameraSession.SELECTION_TARGET, null)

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
            val current = read(prefs).copy(virtualCamera = state.value.virtualCamera)
            val updated = transform(current)
            check(current.environmentReplay == null ||
                (updated.profile == current.profile && updated.overrides == current.overrides)) {
                "Application profiles are locked during environment replay"
            }
            val json = Json.encodeToString(updated.copy(virtualCamera = null))
            check(prefs.edit().clear().putString(CONFIGURATION_KEY, json).commit()) { "Could not save configuration" }
            state.value = updated
            Unit
        }

        override fun setVirtualCamera(session: VirtualCameraSession?) = synchronized(lock) {
            val json = session?.let { Json.encodeToString(it) }
            check(frameworkPrefs.edit().putString(VIRTUAL_CAMERA, json).commit()) { "Could not save virtual camera session" }
            state.value = state.value.copy(virtualCamera = session)
        }

        override fun synchronize(service: XposedService): PendingAppReloads = synchronized(lock) {
            val remote = service.getRemotePreferences(NAME)
            val values = remote.all
            val current = read(prefs).copy(virtualCamera = state.value.virtualCamera)
            val previous = try {
                values.takeIf { it.isNotEmpty() }?.let(::read)
            } catch (_: SerializationException) {
                null
            }
            var pending = pendingAppReloads()
            val previousDeviceRevision = values[DEVICE_REVISION] as? String
            val previewTarget = cameraPreviewTarget
            val previousPreviewTarget = values[APP_CAMERA_PREVIEW] as? String
            if (previous == current && CONFIGURATION_KEY in values && previousDeviceRevision != null &&
                values[APP_REPLAY] is Boolean && previousPreviewTarget == previewTarget
            ) {
                return@synchronized pending
            }

            val camera = current.virtualCamera
            if (previous == null || previous.profile != current.profile ||
                previous.scope != current.scope || previous.overrides != current.overrides ||
                previous.virtualCamera != camera || previousPreviewTarget != previewTarget ||
                previous.device.active.identifierProfile() != current.device.active.identifierProfile() ||
                (previous.environmentReplay == null) != (current.environmentReplay == null)
            ) {
                val approved = service.scope.toSet()
                val changed = changedApprovedAppProfiles(approved, previous, current) +
                    if (previousPreviewTarget != previewTarget) {
                        listOfNotNull(previousPreviewTarget, previewTarget).filter { it in approved }
                    } else emptyList()
                if (changed.isNotEmpty()) {
                    // Journal before publishing. A process may observe this mirror even if a reload later fails.
                    pending = PendingAppReloads(pending.generation + 1, pending.packages + changed)
                    savePendingReloads(pending)
                }
            }
            val deviceRevision = previousDeviceRevision?.takeIf {
                previous?.device == current.device && previous.environmentReplay == current.environmentReplay
            } ?: UUID.randomUUID().toString()
            val editor = remote.edit().clear()
                .putString(CONFIGURATION_KEY, Json.encodeToString(current))
                .putString(DEVICE_REVISION, deviceRevision)
                .putBoolean(APP_REPLAY, current.environmentReplay != null)
            if (camera != null) editor.putString(APP_CAMERA, Json.encodeToString(camera))
            if (previewTarget != null) editor.putString(APP_CAMERA_PREVIEW, previewTarget)
            check(editor.commit()) { "Could not synchronize configuration to Xposed" }
            previous?.virtualCamera?.remoteFile?.takeUnless { it == camera?.remoteFile }?.let { file ->
                runCatching { service.deleteRemoteFile(file) }
                    .onFailure { Log.w("GuiseService", "Could not delete inactive camera media", it) }
            }
            pending
        }

        override fun completeAppReloads(generation: Long, packages: Set<String>) = synchronized(lock) {
            val pending = pendingAppReloads()
            if (pending.generation != generation) return@synchronized
            val remaining = pending.packages - packages
            savePendingReloads(PendingAppReloads(generation, remaining))
        }

        override fun pendingAppReloads() = synchronized(lock) {
            PendingAppReloads(
                frameworkPrefs.getLong(RELOAD_GENERATION, 0),
                frameworkPrefs.getStringSet(RELOAD_PACKAGES, null).orEmpty(),
            )
        }

        private fun savePendingReloads(pending: PendingAppReloads) {
            val editor = frameworkPrefs.edit()
                .putLong(RELOAD_GENERATION, pending.generation)
                .putStringSet(RELOAD_PACKAGES, pending.packages.takeUnless { it.isEmpty() })
            check(editor.commit()) { "Could not save pending application reloads" }
        }

        override fun get(packageName: String) = state.value.overrideFor(packageName)
        override fun isEnabled(packageName: String) = state.value.effectiveProfile(packageName).isAvailable
    }

    internal data class AppProcessProfile(
        val profile: HookProfiles,
        val camera: VirtualCameraSession?,
        val prepareCameraPreview: Boolean = camera != null,
    )

    class Hooked(private val prefs: SharedPreferences) : ModuleStore.Hooked() {
        internal fun forPackage(packageName: String): AppProcessProfile {
            val values = prefs.all
            val replayActive = values[APP_REPLAY] as? Boolean
            val configuration = values[CONFIGURATION_KEY] as? String
            if (replayActive == null || configuration == null) {
                val legacy = read(values)
                return AppProcessProfile(legacy.effectiveProfile(packageName), legacy.cameraFor(packageName))
            }
            val profile = if (replayActive) HookProfiles.Empty.copy(packageName = packageName)
            else runtimeConfigurationJson.decodeFromString<AppRuntimeConfiguration>(configuration).forPackage(packageName)
            val camera = (values[APP_CAMERA] as? String)?.let { Json.decodeFromString<VirtualCameraSession>(it) }
            val activeCamera = camera?.takeIf { it.packageName == packageName }
            return AppProcessProfile(profile, activeCamera, activeCamera != null || values[APP_CAMERA_PREVIEW] == packageName)
        }

        override fun get(packageName: String) = forPackage(packageName).profile
        override fun isEnabled(packageName: String) = get(packageName).isAvailable
    }

    internal fun configurationJson(prefs: SharedPreferences): String? =
        prefs.getString(CONFIGURATION_KEY, null)

    internal fun cameraSession(prefs: SharedPreferences): VirtualCameraSession? =
        prefs.getString(APP_CAMERA, null)?.let { Json.decodeFromString<VirtualCameraSession>(it) }

    internal fun deviceRevision(prefs: SharedPreferences): String? = prefs.getString(DEVICE_REVISION, null)

    private fun read(prefs: SharedPreferences): ModuleConfiguration = read(prefs.all)

    private fun read(values: Map<String, *>): ModuleConfiguration {
        if (CONFIGURATION_KEY in values) {
            val json = values[CONFIGURATION_KEY] as? String ?: throw SerializationException("Invalid module configuration")
            return Json.decodeFromString<ModuleConfiguration>(json)
        }
        val overrides = values.mapNotNull { (packageName, value) ->
            val profile = (value as? String)?.let(HookProfiles.Companion::fromJsonStr)
            if (profile?.isAvailable == true) packageName to profile else null
        }.toMap()
        return ModuleConfiguration(overrides = overrides)
    }
}
