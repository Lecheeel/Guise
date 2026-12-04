package io.github.lecheeel.guise.client

import android.content.SharedPreferences
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps an undelivered request across Activity or process recreation. */
internal class PendingDeviceScope(
    private val preferences: SharedPreferences,
    private val isDeviceProfileEnabled: () -> Boolean,
    private val submit: () -> Boolean,
) {
    private val mutex = Mutex()

    suspend fun onProfileSaved(wasEnabled: Boolean) = mutex.withLock {
        if (!wasEnabled && isDeviceProfileEnabled()) {
            preferences.edit().putBoolean(PENDING, true).apply()
        }
        dispatch()
    }

    suspend fun onFrameworkAvailable() = mutex.withLock { dispatch() }

    private fun dispatch() {
        if (!preferences.getBoolean(PENDING, false)) return
        if (!isDeviceProfileEnabled() || submit()) {
            preferences.edit().remove(PENDING).apply()
        }
    }

    private companion object {
        const val PENDING = "pending_device_scope"
    }
}
