package io.github.lecheeel.guise.client

import android.content.SharedPreferences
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
    private val approvedDeviceScopes: () -> Set<String>,
    private val submit: (applications: Set<String>, device: Set<String>) -> Boolean,
) {
    private val mutex = Mutex()

    suspend fun onAllowlistSaved(packages: Set<String>) = onAppSettingsSaved(packages, emptySet())

    suspend fun onAppSettingsSaved(allowlist: Set<String>, editedPackages: Set<String>) = update { pending ->
        pending.copy(allowlist = pending.allowlist + allowlist, individual = pending.individual + editedPackages)
    }

    suspend fun onAppProfileSaved(packageName: String) = onAppSettingsSaved(emptySet(), setOf(packageName))

    suspend fun onFrameworkAvailable() = update { it }

    suspend fun snapshot(): PendingScopes = mutex.withLock {
        val pending = readRequests()
        val current = configuration()
        val manualScopes = current.device.requiredDeviceScopes()
        val replay = current.environmentReplay
        val requiredScopes = manualScopes + replay?.requiredDeviceScopes.orEmpty()
        val available = resolveDeviceScopes(requiredScopes)
        val approved = approvedDeviceScopes()
        val devicePending = available.any { it !in approved }
        PendingScopes((pending.allowlist + pending.individual).sorted(), devicePending)
    }

    private fun readRequests() = Requests(
        preferences.getStringSet(ALLOWLIST, null).orEmpty(),
        preferences.getStringSet(INDIVIDUAL, null).orEmpty(),
        preferences.getStringSet(DEVICE_SUBMITTED, null).orEmpty(),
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
        val session = replay?.scopeSession
        val manualScopes = current.device.requiredDeviceScopes()
        val approved = approvedDeviceScopes()
        val manualAvailable = resolveDeviceScopes(manualScopes)
        val deviceSubmitted = requested.deviceSubmitted.intersect(manualAvailable) - approved
        val activeScopes = replay?.requiredDeviceScopes ?: manualScopes
        val activeAvailable = resolveDeviceScopes(activeScopes)
        val replaySubmitted = requested.replayScopesFor(session) - approved
        val alreadySubmitted = if (replay == null) deviceSubmitted else replaySubmitted + deviceSubmitted
        val devicePackages = if (activeScopes.isEmpty()) emptySet() else activeAvailable - approved - alreadySubmitted
        val pending = Requests(
            allowlist = allowlist.intersect(applications),
            individual = requested.individual.intersect(applications),
            deviceSubmitted = deviceSubmitted,
            replaySession = session,
            replaySubmitted = replaySubmitted,
        )
        if (pending != stored) persist(pending)
        if ((applications.isNotEmpty() || devicePackages.isNotEmpty()) && submit(applications, devicePackages)) {
            persist(Requests(
                deviceSubmitted = deviceSubmitted + devicePackages.intersect(manualAvailable),
                replaySession = session,
                replaySubmitted = if (replay == null) emptySet() else replaySubmitted + devicePackages,
            ))
        }
    }

    private val EnvironmentReplay.scopeSession get() = sessionId ?: recordId

    private fun persist(pending: Requests) {
        preferences.edit()
            .putStringSet(ALLOWLIST, pending.allowlist.takeUnless { it.isEmpty() })
            .putStringSet(INDIVIDUAL, pending.individual.takeUnless { it.isEmpty() })
            .remove(LEGACY_DEVICE_PENDING)
            .putStringSet(DEVICE_SUBMITTED, pending.deviceSubmitted.takeUnless { it.isEmpty() })
            .putString(REPLAY_SESSION, pending.replaySession)
            .putStringSet(REPLAY_SUBMITTED, pending.replaySubmitted.takeUnless { it.isEmpty() })
            .apply()
    }

    private data class Requests(
        val allowlist: Set<String> = emptySet(),
        val individual: Set<String> = emptySet(),
        val deviceSubmitted: Set<String> = emptySet(),
        val replaySession: String? = null,
        val replaySubmitted: Set<String> = emptySet(),
    ) {
        fun replayScopesFor(session: String?): Set<String> =
            if (session != null && session == replaySession) replaySubmitted else emptySet()
    }

    private companion object {
        const val ALLOWLIST = "pending_allowlist_scope"
        const val INDIVIDUAL = "pending_individual_scope"
        const val LEGACY_DEVICE_PENDING = "pending_device_scope"
        const val DEVICE_SUBMITTED = "device_scopes_submitted"
        const val REPLAY_SESSION = "replay_scope_session"
        const val REPLAY_SUBMITTED = "replay_scopes_submitted"
    }
}

internal data class PendingScopes(val applications: List<String>, val device: Boolean)
