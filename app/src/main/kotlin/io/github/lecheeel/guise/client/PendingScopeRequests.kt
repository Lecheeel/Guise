package io.github.lecheeel.guise.client

import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Persists scope requests until they can be submitted to the framework for approval. */
internal class PendingScopeRequests(
    private val preferences: SharedPreferences,
    private val configuration: () -> ModuleConfiguration,
    private val isInstalled: (String) -> Boolean,
    private val resolveDeviceScopes: (Set<String>) -> Set<String>,
    private val submit: (applications: Set<String>, device: Set<String>) -> Boolean,
) {
    private val mutex = Mutex()

    suspend fun onDeviceProfileSaved(wasEnabled: Boolean) = update { pending ->
        pending.copy(device = pending.device || !wasEnabled)
    }

    suspend fun onAllowlistSaved(packages: Set<String>) = update { pending ->
        pending.copy(allowlist = pending.allowlist + packages)
    }

    suspend fun onAppProfileSaved(packageName: String) = update { pending ->
        pending.copy(individual = pending.individual + packageName)
    }

    suspend fun onFrameworkAvailable() = update { it }

    suspend fun snapshot(): PendingScopes = mutex.withLock {
        val pending = readRequests()
        val current = configuration()
        val devicePending = (pending.device && current.device.enabled) ||
            replayScopesRemaining(current.environmentReplay, pending).isNotEmpty()
        PendingScopes((pending.allowlist + pending.individual).sorted(), devicePending)
    }

    private fun readRequests() = Requests(
        preferences.getStringSet(ALLOWLIST, null).orEmpty(),
        preferences.getStringSet(INDIVIDUAL, null).orEmpty(),
        preferences.getBoolean(DEVICE, false),
        preferences.getString(REPLAY_SESSION, null),
        preferences.getStringSet(REPLAY_SUBMITTED, null).orEmpty(),
    )

    private suspend fun update(change: (Requests) -> Requests) = mutex.withLock {
        val stored = readRequests()
        val requested = change(stored)
        val current = configuration()
        val allowlist = if (current.scope.mode == ScopeMode.ALLOWLIST) requested.allowlist else emptySet()
        val applications = (allowlist + requested.individual).filterTo(mutableSetOf()) { packageName ->
            current.hasConfiguredProfile(packageName) && isInstalled(packageName)
        }
        val replay = current.environmentReplay
        val session = replay?.let { it.sessionId ?: it.recordId }
        val manual = requested.device && current.device.enabled
        // Manual device settings resume after replay, so keep their pending request until then.
        val devicePackages = if (replay == null && manual) {
            resolveDeviceScopes(DeviceServiceScope.manualProfilePackages)
        } else replayScopesRemaining(replay, requested)
        val pending = Requests(
            allowlist = allowlist.intersect(applications),
            individual = requested.individual.intersect(applications),
            device = manual && (replay != null || devicePackages.isNotEmpty()),
            replaySession = session,
            replaySubmitted = requested.replaySubmitted.takeIf { session != null && session == requested.replaySession }.orEmpty(),
        )
        if (pending != stored) persist(pending)
        if ((applications.isNotEmpty() || devicePackages.isNotEmpty()) && submit(applications, devicePackages)) {
            persist(Requests(
                device = pending.device && replay != null,
                replaySession = session,
                replaySubmitted = if (replay == null) emptySet() else pending.replaySubmitted + devicePackages,
            ))
        }
    }

    private fun replayScopesRemaining(replay: EnvironmentReplay?, state: Requests): Set<String> {
        replay ?: return emptySet()
        val submitted = state.replaySubmitted.takeIf { (replay.sessionId ?: replay.recordId) == state.replaySession }.orEmpty()
        val remaining = replay.requiredDeviceScopes - submitted
        return if (remaining.isEmpty()) emptySet() else resolveDeviceScopes(remaining)
    }

    private fun persist(pending: Requests) {
        preferences.edit()
            .putStringSet(ALLOWLIST, pending.allowlist.takeUnless { it.isEmpty() })
            .putStringSet(INDIVIDUAL, pending.individual.takeUnless { it.isEmpty() })
            .putBoolean(DEVICE, pending.device)
            .putString(REPLAY_SESSION, pending.replaySession)
            .putStringSet(REPLAY_SUBMITTED, pending.replaySubmitted.takeUnless { it.isEmpty() })
            .apply()
    }

    private data class Requests(
        val allowlist: Set<String> = emptySet(),
        val individual: Set<String> = emptySet(),
        val device: Boolean = false,
        val replaySession: String? = null,
        val replaySubmitted: Set<String> = emptySet(),
    )

    private companion object {
        const val ALLOWLIST = "pending_allowlist_scope"
        const val INDIVIDUAL = "pending_individual_scope"
        const val DEVICE = "pending_device_scope"
        const val REPLAY_SESSION = "replay_scope_session"
        const val REPLAY_SUBMITTED = "replay_scopes_submitted"
    }
}

internal data class PendingScopes(val applications: List<String>, val device: Boolean)
