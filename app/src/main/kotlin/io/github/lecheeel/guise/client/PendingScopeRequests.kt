package io.github.lecheeel.guise.client

import android.content.SharedPreferences
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Persists scope requests until they can be submitted to the framework for approval. */
internal class PendingScopeRequests(
    private val preferences: SharedPreferences,
    private val configuration: () -> ModuleConfiguration,
    private val isInstalled: (String) -> Boolean,
    private val submit: (applications: Set<String>, device: Boolean) -> Boolean,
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
        PendingScopes((pending.allowlist + pending.individual).sorted(), pending.device)
    }

    private fun readRequests() = Requests(
        preferences.getStringSet(ALLOWLIST, null).orEmpty(),
        preferences.getStringSet(INDIVIDUAL, null).orEmpty(),
        preferences.getBoolean(DEVICE, false),
    )

    private suspend fun update(change: (Requests) -> Requests) = mutex.withLock {
        val stored = readRequests()
        val requested = change(stored)
        if (requested == EMPTY) return@withLock

        val current = configuration()
        val allowlist = if (current.scope.mode == ScopeMode.ALLOWLIST) requested.allowlist else emptySet()
        val applications = (allowlist + requested.individual).filterTo(mutableSetOf()) { packageName ->
            current.hasConfiguredProfile(packageName) && isInstalled(packageName)
        }
        val pending = Requests(
            allowlist = allowlist.intersect(applications),
            individual = requested.individual.intersect(applications),
            device = requested.device && (current.device.enabled || current.environmentReplay != null),
        )
        if (pending != stored) persist(pending)
        if (pending != EMPTY && submit(applications, pending.device)) persist(EMPTY)
    }

    private fun persist(pending: Requests) {
        preferences.edit()
            .putStringSet(ALLOWLIST, pending.allowlist.takeUnless { it.isEmpty() })
            .putStringSet(INDIVIDUAL, pending.individual.takeUnless { it.isEmpty() })
            .putBoolean(DEVICE, pending.device)
            .apply()
    }

    private data class Requests(
        val allowlist: Set<String> = emptySet(),
        val individual: Set<String> = emptySet(),
        val device: Boolean = false,
    )

    private companion object {
        val EMPTY = Requests()
        const val ALLOWLIST = "pending_allowlist_scope"
        const val INDIVIDUAL = "pending_individual_scope"
        const val DEVICE = "pending_device_scope"
    }
}

internal data class PendingScopes(val applications: List<String>, val device: Boolean)
