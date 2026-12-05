package io.github.lecheeel.guise.client

import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps eligible requests until their scope is approved, including ones already sent for review. */
internal class PendingScopeRequests(
    private val preferences: SharedPreferences,
    private val configuration: () -> ModuleConfiguration,
    private val isInstalled: (String) -> Boolean,
    private val resolveDeviceScopes: (Set<String>) -> Set<String>,
    private val approvedScopes: () -> Set<String>,
    private val submit: (applications: Set<String>, device: Set<String>) -> Boolean,
) {
    private val mutex = Mutex()

    suspend fun onAllowlistSaved(packages: Set<String>) = onAppSettingsSaved(packages, emptySet())

    suspend fun onAppSettingsSaved(allowlist: Set<String>, editedPackages: Set<String>) = update { pending ->
        pending.copy(allowlist = pending.allowlist + allowlist, individual = pending.individual + editedPackages)
    }

    suspend fun onAppProfileSaved(packageName: String) = onAppSettingsSaved(emptySet(), setOf(packageName))

    suspend fun onFrameworkAvailable() = update { it }

    suspend fun onScopeUpdated() = update(deliver = false) { it }

    suspend fun snapshot(): PendingScopes = mutex.withLock {
        val pending = readRequests()
        val current = configuration()
        val manualScopes = current.device.requiredDeviceScopes()
        val replay = current.environmentReplay
        val requiredScopes = manualScopes + replay?.requiredDeviceScopes.orEmpty()
        val available = resolveDeviceScopes(requiredScopes)
        val approved = approvedScopes()
        val devicePending = available.any { it !in approved }
        val applications = eligibleApplications(pending, current, approved)
        PendingScopes(applications.sorted(), devicePending, (pending.applicationSubmitted intersect applications).sorted())
    }

    private fun readRequests() = Requests(
        allowlist = preferences.getStringSet(ALLOWLIST, null).orEmpty(),
        individual = preferences.getStringSet(INDIVIDUAL, null).orEmpty(),
        applicationSubmitted = preferences.getStringSet(APPLICATION_SUBMITTED, null).orEmpty(),
        deviceSubmitted = preferences.getStringSet(DEVICE_SUBMITTED, null).orEmpty(),
        replaySession = preferences.getString(REPLAY_SESSION, null),
        replaySubmitted = preferences.getStringSet(REPLAY_SUBMITTED, null).orEmpty(),
    )

    private suspend fun update(deliver: Boolean = true, change: (Requests) -> Requests) = mutex.withLock {
        val stored = readRequests()
        val requested = change(stored)
        val current = configuration()
        val approved = approvedScopes()
        val applications = eligibleApplications(requested, current, approved)
        val replay = current.environmentReplay
        val session = replay?.scopeSession
        val manualScopes = current.device.requiredDeviceScopes()
        val manualAvailable = resolveDeviceScopes(manualScopes)
        val deviceSubmitted = requested.deviceSubmitted.intersect(manualAvailable) - approved
        val activeScopes = replay?.requiredDeviceScopes ?: manualScopes
        val activeAvailable = resolveDeviceScopes(activeScopes)
        val replaySubmitted = requested.replayScopesFor(session) - approved
        val alreadySubmitted = if (replay == null) deviceSubmitted else replaySubmitted + deviceSubmitted
        val devicePackages = if (activeScopes.isEmpty()) emptySet() else activeAvailable - approved - alreadySubmitted
        val pending = Requests(
            allowlist = if (current.scope.mode == ScopeMode.ALLOWLIST) requested.allowlist.intersect(applications) else emptySet(),
            individual = requested.individual.intersect(applications),
            applicationSubmitted = requested.applicationSubmitted.intersect(applications),
            deviceSubmitted = deviceSubmitted,
            replaySession = session,
            replaySubmitted = replaySubmitted,
        )
        if (pending != stored) persist(pending)
        val applicationPackages = applications - pending.applicationSubmitted
        if (deliver && (applicationPackages.isNotEmpty() || devicePackages.isNotEmpty()) && submit(applicationPackages, devicePackages)) {
            persist(pending.copy(
                applicationSubmitted = pending.applicationSubmitted + applicationPackages,
                deviceSubmitted = deviceSubmitted + devicePackages.intersect(manualAvailable),
                replaySubmitted = if (replay == null) emptySet() else replaySubmitted + devicePackages,
            ))
        }
    }

    private fun eligibleApplications(requested: Requests, current: ModuleConfiguration, approved: Set<String>): Set<String> {
        val candidates = if (current.scope.mode == ScopeMode.ALLOWLIST) requested.allowlist + requested.individual else requested.individual
        return candidates.filterTo(mutableSetOf()) { packageName ->
            packageName !in approved && current.hasConfiguredProfile(packageName) && isInstalled(packageName)
        }
    }

    private val EnvironmentReplay.scopeSession get() = sessionId ?: recordId

    private fun persist(pending: Requests) {
        preferences.edit()
            .putStringSet(ALLOWLIST, pending.allowlist.takeUnless { it.isEmpty() })
            .putStringSet(INDIVIDUAL, pending.individual.takeUnless { it.isEmpty() })
            .putStringSet(APPLICATION_SUBMITTED, pending.applicationSubmitted.takeUnless { it.isEmpty() })
            .remove(LEGACY_DEVICE_PENDING)
            .putStringSet(DEVICE_SUBMITTED, pending.deviceSubmitted.takeUnless { it.isEmpty() })
            .putString(REPLAY_SESSION, pending.replaySession)
            .putStringSet(REPLAY_SUBMITTED, pending.replaySubmitted.takeUnless { it.isEmpty() })
            .apply()
    }

    private data class Requests(
        val allowlist: Set<String> = emptySet(),
        val individual: Set<String> = emptySet(),
        val applicationSubmitted: Set<String> = emptySet(),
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
        const val APPLICATION_SUBMITTED = "app_scopes_submitted"
        const val LEGACY_DEVICE_PENDING = "pending_device_scope"
        const val DEVICE_SUBMITTED = "device_scopes_submitted"
        const val REPLAY_SESSION = "replay_scope_session"
        const val REPLAY_SUBMITTED = "replay_scopes_submitted"
    }
}

internal data class PendingScopes(val applications: List<String>, val device: Boolean, val submittedApplications: List<String>)
