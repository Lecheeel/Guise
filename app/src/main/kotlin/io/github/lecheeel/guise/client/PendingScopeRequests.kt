package io.github.lecheeel.guise.client

import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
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
    private val requestedScopes: () -> Set<String> = { emptySet() },
) {
    private val mutex = Mutex()

    suspend fun onAllowlistSaved(packages: Set<String>) = onAppSettingsSaved(packages, emptySet())

    suspend fun onAppSettingsSaved(allowlist: Set<String>, editedPackages: Set<String>) {
        update { pending ->
            pending.copy(allowlist = pending.allowlist + allowlist, individual = pending.individual + editedPackages)
        }
    }

    suspend fun onAppProfileSaved(packageName: String) = onAppSettingsSaved(emptySet(), setOf(packageName))

    suspend fun onFrameworkAvailable() { update { it } }

    suspend fun onScopeUpdated() { update(deliver = false) { it } }

    suspend fun onRequestUnapproved(packages: Set<String>) {
        update(deliver = false) { pending ->
            pending.copy(unapproved = pending.unapproved + (packages - requestedScopes()))
        }
    }

    suspend fun retryRequests(): Boolean = update(retry = true) { it }

    suspend fun snapshot(): PendingScopes = mutex.withLock {
        val pending = readRequests()
        val current = configuration()
        val device = current.deviceRequests()
        val approved = approvedScopes()
        val applications = eligibleApplications(pending, current, approved)
        val active = device.active - approved
        val deferred = device.manual - device.active - approved
        val deviceSubmitted = pending.deviceSubmitted + pending.replayScopesFor(device.session)
        val inFlight = requestedScopes()
        val unapproved = pending.unapproved.intersect(applications + active + deferred) - inFlight
        PendingScopes(
            applications = applications.sorted(),
            submittedApplications = ((pending.applicationSubmitted + inFlight).intersect(applications) - unapproved).sorted(),
            devicePackages = active.sorted(),
            submittedDevicePackages = ((deviceSubmitted + inFlight).intersect(active) - unapproved).sorted(),
            deferredDevicePackages = deferred.sorted(),
            unapproved = unapproved.sorted(),
        )
    }

    private fun readRequests() = Requests(
        allowlist = preferences.getStringSet(ALLOWLIST, null).orEmpty(),
        individual = preferences.getStringSet(INDIVIDUAL, null).orEmpty(),
        applicationSubmitted = preferences.getStringSet(APPLICATION_SUBMITTED, null).orEmpty(),
        deviceSubmitted = preferences.getStringSet(DEVICE_SUBMITTED, null).orEmpty(),
        replaySession = preferences.getString(REPLAY_SESSION, null),
        replaySubmitted = preferences.getStringSet(REPLAY_SUBMITTED, null).orEmpty(),
        unapproved = preferences.getStringSet(UNAPPROVED, null).orEmpty(),
    )

    private suspend fun update(deliver: Boolean = true, retry: Boolean = false, change: (Requests) -> Requests): Boolean = mutex.withLock {
        val stored = readRequests()
        val requested = change(stored)
        val current = configuration()
        val approved = approvedScopes()
        val applications = eligibleApplications(requested, current, approved)
        val device = current.deviceRequests()
        val session = device.session
        val deviceSubmitted = requested.deviceSubmitted.intersect(device.manual) - approved
        val replaySubmitted = requested.replayScopesFor(session) - approved
        val expiredReplay = if (session == requested.replaySession) emptySet() else DeviceServiceScope.packages - device.manual
        val unapproved = requested.unapproved.intersect(applications + device.manual + device.active + replaySubmitted) -
            approved - expiredReplay
        val pending = Requests(
            allowlist = if (current.scope.mode == ScopeMode.ALLOWLIST) requested.allowlist.intersect(applications) else emptySet(),
            individual = requested.individual.intersect(applications),
            applicationSubmitted = requested.applicationSubmitted.intersect(applications),
            deviceSubmitted = deviceSubmitted,
            replaySession = session,
            replaySubmitted = replaySubmitted,
            unapproved = unapproved,
        )
        if (pending != stored) persist(pending)
        if (!deliver) return@withLock false
        val inFlight = requestedScopes()
        val appDeliveryBlock = if (retry) inFlight else pending.applicationSubmitted + unapproved
        val deviceDeliveryBlock = if (retry) inFlight else deviceSubmitted + replaySubmitted + unapproved
        val applicationPackages = applications - appDeliveryBlock
        val devicePackages = device.active - approved - deviceDeliveryBlock
        if (applicationPackages.isEmpty() && devicePackages.isEmpty()) return@withLock false
        if (!submit(applicationPackages, devicePackages)) return@withLock false
        persist(pending.copy(
            applicationSubmitted = pending.applicationSubmitted + applicationPackages,
            deviceSubmitted = deviceSubmitted + devicePackages.intersect(device.manual),
            replaySubmitted = if (session == null) emptySet() else replaySubmitted + devicePackages,
            unapproved = unapproved - applicationPackages - devicePackages,
        ))
        true
    }

    private fun eligibleApplications(requested: Requests, current: ModuleConfiguration, approved: Set<String>): Set<String> {
        val candidates = if (current.scope.mode == ScopeMode.ALLOWLIST) requested.allowlist + requested.individual else requested.individual
        return candidates.filterTo(mutableSetOf()) { packageName ->
            packageName !in approved && current.hasConfiguredProfile(packageName) && isInstalled(packageName)
        }
    }

    private val EnvironmentReplay.scopeSession get() = sessionId ?: recordId

    private fun ModuleConfiguration.deviceRequests(): DeviceRequests {
        val manual = resolveDeviceScopes(device.requiredDeviceScopes())
        val replay = environmentReplay ?: return DeviceRequests(manual, manual, null)
        return DeviceRequests(manual, resolveDeviceScopes(replay.requiredDeviceScopes), replay.scopeSession)
    }

    private fun persist(pending: Requests) {
        preferences.edit()
            .putStringSet(ALLOWLIST, pending.allowlist.takeUnless { it.isEmpty() })
            .putStringSet(INDIVIDUAL, pending.individual.takeUnless { it.isEmpty() })
            .putStringSet(APPLICATION_SUBMITTED, pending.applicationSubmitted.takeUnless { it.isEmpty() })
            .remove(LEGACY_DEVICE_PENDING)
            .putStringSet(DEVICE_SUBMITTED, pending.deviceSubmitted.takeUnless { it.isEmpty() })
            .putString(REPLAY_SESSION, pending.replaySession)
            .putStringSet(REPLAY_SUBMITTED, pending.replaySubmitted.takeUnless { it.isEmpty() })
            .putStringSet(UNAPPROVED, pending.unapproved.takeUnless { it.isEmpty() })
            .apply()
    }

    private data class Requests(
        val allowlist: Set<String> = emptySet(),
        val individual: Set<String> = emptySet(),
        val applicationSubmitted: Set<String> = emptySet(),
        val deviceSubmitted: Set<String> = emptySet(),
        val replaySession: String? = null,
        val replaySubmitted: Set<String> = emptySet(),
        val unapproved: Set<String> = emptySet(),
    ) {
        fun replayScopesFor(session: String?): Set<String> =
            if (session != null && session == replaySession) replaySubmitted else emptySet()
    }

    private data class DeviceRequests(val manual: Set<String>, val active: Set<String>, val session: String?)

    private companion object {
        const val ALLOWLIST = "pending_allowlist_scope"
        const val INDIVIDUAL = "pending_individual_scope"
        const val APPLICATION_SUBMITTED = "app_scopes_submitted"
        const val LEGACY_DEVICE_PENDING = "pending_device_scope"
        const val DEVICE_SUBMITTED = "device_scopes_submitted"
        const val REPLAY_SESSION = "replay_scope_session"
        const val REPLAY_SUBMITTED = "replay_scopes_submitted"
        const val UNAPPROVED = "scope_requests_unapproved"
    }
}

internal data class PendingScopes(
    val applications: List<String>,
    val submittedApplications: List<String>,
    val devicePackages: List<String>,
    val submittedDevicePackages: List<String>,
    val deferredDevicePackages: List<String>,
    val unapproved: List<String>,
) {
    val device: Boolean get() = devicePackages.isNotEmpty() || deferredDevicePackages.isNotEmpty()
}
