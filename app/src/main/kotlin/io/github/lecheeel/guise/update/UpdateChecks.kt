package io.github.lecheeel.guise.update

import android.content.SharedPreferences
import androidx.annotation.MainThread
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

internal data class UpdateVersion(val name: String, val code: Long)

internal data class UpdateStatus(
    val automatic: Boolean,
    val latest: UpdateVersion?,
    val ignoredVersion: Long,
    val checking: Boolean = false,
    val result: UpdateCheck? = null,
) {
    val reminder: UpdateVersion? get() = latest?.takeIf { automatic && it.code != ignoredVersion }
}

internal class UpdateChecks(
    private val preferences: SharedPreferences,
    installedCode: Long,
    private val query: suspend () -> UpdateCheck,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val status = MutableStateFlow(UpdateStatus(
        automatic = preferences.getBoolean(AUTOMATIC, false),
        latest = preferences.getLong(LATEST_CODE, 0).takeIf { it > installedCode }?.let { code ->
            preferences.getString(LATEST_NAME, null)?.let { UpdateVersion(it, code) }
        },
        ignoredVersion = preferences.getLong(IGNORED_VERSION, 0),
    ))

    val state = status.asStateFlow()

    @MainThread
    fun setAutomatic(enabled: Boolean) {
        preferences.edit { putBoolean(AUTOMATIC, enabled) }
        status.value = status.value.copy(automatic = enabled)
    }

    @MainThread
    fun setIgnored(version: Long, ignored: Boolean) {
        if (status.value.latest?.code != version) return
        val ignoredVersion = if (ignored) version else 0L
        preferences.edit { putLong(IGNORED_VERSION, ignoredVersion) }
        status.value = status.value.copy(ignoredVersion = ignoredVersion)
    }

    @MainThread
    suspend fun check(automatic: Boolean = false) {
        if (status.value.checking || (automatic && (!status.value.automatic || !isDue()))) return
        status.value = status.value.copy(checking = true)
        try {
            val result = query()
            val latest = (result as? UpdateCheck.Available)?.offer?.let { UpdateVersion(it.version, it.versionCode) }
            preferences.edit {
                putLong(LAST_CHECK, clockMillis())
                putBoolean(LAST_SUCCEEDED, true)
                if (latest == null) {
                    remove(LATEST_CODE)
                    remove(LATEST_NAME)
                } else {
                    putLong(LATEST_CODE, latest.code)
                    putString(LATEST_NAME, latest.name)
                }
            }
            status.value = status.value.copy(result = result, latest = latest)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            preferences.edit {
                putLong(LAST_CHECK, clockMillis())
                putBoolean(LAST_SUCCEEDED, false)
            }
            if (!automatic) throw error
        } finally {
            status.value = status.value.copy(checking = false)
        }
    }

    private fun isDue(): Boolean {
        val interval = TimeUnit.HOURS.toMillis(if (preferences.getBoolean(LAST_SUCCEEDED, false)) 24 else 1)
        val lastCheck = preferences.getLong(LAST_CHECK, Long.MIN_VALUE)
        val now = clockMillis()
        return lastCheck <= now - interval || lastCheck > now
    }

    private companion object {
        const val AUTOMATIC = "automatic"
        const val LATEST_CODE = "latest_code"
        const val LATEST_NAME = "latest_name"
        const val IGNORED_VERSION = "ignored_version"
        const val LAST_CHECK = "last_check"
        const val LAST_SUCCEEDED = "last_succeeded"
    }
}
