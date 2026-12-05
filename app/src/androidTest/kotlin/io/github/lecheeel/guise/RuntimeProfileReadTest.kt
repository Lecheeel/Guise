package io.github.lecheeel.guise

import android.content.Context
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ReplayBluetoothAdvertisement
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID
import kotlin.system.measureNanoTime

class RuntimeProfileReadTest {
    @Test
    fun liveAppReaderKeepsLegacyProfilesAndSkipsReplayConfiguration() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "runtime-config-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val target = "com.example.selected"
        val profile = HookProfiles(fontScale = 1.4f)
        val configuration = ModuleConfiguration(profile = profile, scope = AppScope(ScopeMode.BLOCKLIST),
            overrides = (0 until 120).associate { "com.example.override$it" to HookProfiles(fontScale = 1.1f) })
        val replay = EnvironmentReplay("record", 1L, HookProfiles.Empty, bluetooth = (0 until 80).map { index ->
            ReplayBluetoothAdvertisement("0A:00:00:00:00:%02X".format(index), -55, -4, true, "ef".repeat(192))
        })
        val reader = SharedPreferenceModuleStore.Hooked(prefs)
        try {
            check(prefs.edit().putString(target, profile.toJsonStr()).commit())
            assertEquals(profile.copy(packageName = target), reader.get(target))
            for (snapshot in listOf(configuration, configuration.copy(environmentReplay = replay))) {
                val json = Json.encodeToString(snapshot)
                val expected = snapshot.effectiveProfile(target)
                val baseline = mutableListOf<Long>()
                val projected = mutableListOf<Long>()
                repeat(15) { round ->
                    fun sample(useProjection: Boolean): Long {
                        val edit = prefs.edit().clear().putString("@configuration", json)
                        if (useProjection) edit.putBoolean("@app_replay", snapshot.environmentReplay != null)
                        check(edit.commit())
                        assertEquals(expected, reader.get(target))
                        return measureNanoTime { repeat(12) { assertEquals(expected, reader.get(target)) } } / 12
                    }
                    val newFirst = round % 2 != 0
                    val first = sample(newFirst)
                    val second = sample(!newFirst)
                    if (round >= 3) {
                        baseline += if (newFirst) second else first
                        projected += if (newFirst) first else second
                    }
                }
                instrumentation.sendStatus(1, Bundle().apply {
                    putBoolean("replayActive", snapshot.environmentReplay != null)
                    putInt("configurationBytes", json.toByteArray().size)
                    putLong("legacyMedianNanos", baseline.sorted()[baseline.size / 2])
                    putLong("runtimeMedianNanos", projected.sorted()[projected.size / 2])
                })
            }
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
