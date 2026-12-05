package io.github.lecheeel.guise.hook.profile

import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class RuntimeConfigurationTest {
    @Test
    fun projectionsKeepTheSameAppScopeAndDeviceReplayValues() {
        val shared = "com.example.shared"
        val override = "com.example.override"
        val other = "com.example.other"
        val scopes = listOf(
            AppScope(),
            AppScope(allowlist = emptySet()),
            AppScope(allowlist = setOf(shared, override)),
            AppScope(ScopeMode.BLOCKLIST, blocklist = setOf(other)),
        )
        for (scope in scopes) {
            val camera = VirtualCameraSession(override)
            val initial = ModuleConfiguration(
                profile = HookProfiles(fontScale = 1.4f),
                scope = scope,
                overrides = mapOf(override to HookProfiles(fontScale = 1.1f)),
                device = DeviceProfile(enabled = true, profile = HookProfiles(batteryLevel = 15)),
                virtualCamera = camera,
            )
            val state = runtimeConfigurationJson.decodeFromString<AppRuntimeConfiguration>(Json.encodeToString(initial))
            for (packageName in listOf(shared, override, other, "system")) {
                assertEquals(initial.effectiveProfile(packageName), state.forPackage(packageName))
            }
            val replay = EnvironmentReplay("record", 1, HookProfiles(batteryLevel = 34),
                wifi = listOf(ReplayWifi("Fixture", "0A:00:00:00:00:01", 2412, -50, "")))
            for (configuration in listOf(initial, initial.copy(environmentReplay = replay))) {
                val device = runtimeConfigurationJson.decodeFromString<DeviceRuntimeConfiguration>(Json.encodeToString(configuration))
                assertEquals(configuration.activeDeviceProfile, device.activeDeviceProfile)
                assertEquals(configuration.environmentReplay, device.environmentReplay)
            }
        }
    }

    @Test
    fun cameraRemainsAvailableOnlyInItsTargetDuringReplayAcrossMirrorVersions() {
        val target = "com.example.camera"
        val camera = VirtualCameraSession(target)
        val replay = EnvironmentReplay("record", 1, HookProfiles.Empty)
        val configuration = ModuleConfiguration(environmentReplay = replay, virtualCamera = camera)
        val legacy = mapOf("@configuration" to Json.encodeToString(configuration))
        val current = legacy + mapOf("@app_replay" to true, "@app_camera" to Json.encodeToString(camera))
        val stoppedCamera = mapOf(
            "@configuration" to Json.encodeToString(configuration.copy(virtualCamera = null)),
            "@app_replay" to true,
        )
        for ((values, expected) in listOf(legacy to camera, current to camera, stoppedCamera to null)) {
            val preferencesType = SharedPreferences::class.java
            val prefs = Proxy.newProxyInstance(preferencesType.classLoader, arrayOf(preferencesType)) { _, method, _ ->
                check(method.name == "getAll")
                values
            } as SharedPreferences
            val store = SharedPreferenceModuleStore.Hooked(prefs)

            assertEquals(HookProfiles.Empty.copy(packageName = target), store.get(target))
            assertEquals(expected, store.forPackage(target).camera)
            assertNull(store.forPackage("com.example.other").camera)
        }
    }
}
