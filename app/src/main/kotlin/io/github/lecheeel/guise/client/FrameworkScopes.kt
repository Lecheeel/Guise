package io.github.lecheeel.guise.client

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class ScopeBatch<Service : Any>(val service: Service, val packages: Set<String>)

internal class FrameworkScopes<Service : Any>(private val connected: () -> Service?) {
    private val approved = MutableStateFlow<Set<String>?>(null)
    val approvedPackages = approved.asStateFlow()
    private val requests = MutableStateFlow(emptySet<String>())
    val requestedPackages = requests.asStateFlow()
    private val active = mutableMapOf<String, ScopeBatch<Service>>()
    private var owner: Service? = null
    private var revision = 0L

    @Synchronized
    fun beginRead(service: Service): Long? {
        if (connected() !== service) return null
        if (owner !== service) reset(service)
        return ++revision
    }

    @Synchronized
    fun updateApproved(service: Service, readRevision: Long, packages: Set<String>) {
        if (!owns(service) || revision != readRevision) return
        approved.value = packages
        active.keys.removeAll(packages)
        publishRequests()
    }

    @Synchronized
    fun reserve(service: Service, packages: Set<String>): ScopeBatch<Service>? {
        if (!owns(service)) return null
        val missing = packages - approved.value.orEmpty() - active.keys
        if (missing.isEmpty()) return null
        val batch = ScopeBatch(service, missing)
        missing.forEach { active[it] = batch }
        publishRequests()
        return batch
    }

    @Synchronized
    fun finish(batch: ScopeBatch<Service>, granted: Set<String> = emptySet()): Set<String>? {
        if (!owns(batch.service)) return null
        val remaining = batch.packages.filterTo(mutableSetOf()) { active[it] === batch }
        if (remaining.isEmpty()) return null
        val accepted = granted.intersect(remaining)
        approved.value = approved.value.orEmpty() + accepted
        active.keys.removeAll(remaining)
        // An earlier binder read could otherwise replace the newly approved set with an old snapshot.
        revision++
        publishRequests()
        return approved.value.orEmpty().intersect(batch.packages)
    }

    @Synchronized
    fun disconnect(service: Service) {
        if (owner === service) reset(null)
    }

    private fun owns(service: Service) = owner === service && connected() === service

    private fun reset(service: Service?) {
        owner = service
        revision++
        approved.value = null
        active.clear()
        publishRequests()
    }

    private fun publishRequests() { requests.value = active.keys.toSet() }
}
