package io.github.lecheeel.guise.client

import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
internal enum class FrameworkEventKind {
    PROFILES_SAVED_LOCALLY, PROFILES_SYNCED, PROFILE_SYNC_FAILED, RELOAD_RESULT, RELOAD_FAILED, SCOPE_REQUESTED, SCOPE_RESULT, SCOPE_FAILED,
}

@Serializable
internal enum class ReloadFailureStage { LIST_PROCESSES, UPDATE_PENDING_WORK }

@Serializable
internal data class FrameworkEvent(
    val timeMillis: Long,
    val kind: FrameworkEventKind,
    val count: Int = 0,
    val remaining: Int = 0,
    val reloadDetails: List<FrameworkReloadDetail> = emptyList(),
    val omittedReloadDetails: Int = 0,
    val reloadFailureStage: ReloadFailureStage? = null,
) {
    val isProblem: Boolean get() = remaining > 0 || when (kind) {
        FrameworkEventKind.PROFILE_SYNC_FAILED, FrameworkEventKind.RELOAD_FAILED, FrameworkEventKind.SCOPE_FAILED -> true
        FrameworkEventKind.RELOAD_RESULT -> reloadDetails.any { it.outcome.needsRetry }
        else -> false
    }
}

/** Bounded events from the management process, recorded without raw Binder or application logs. */
internal class FrameworkActivityLog(preferences: () -> SharedPreferences) {
    private val prefs by lazy(preferences)
    private val lock = Any()
    private val entries = MutableStateFlow<List<FrameworkEvent>?>(null)
    private val updates = Channel<FrameworkEvent>(LIMIT, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val events = flow {
        snapshot()
        emitAll(entries.filterNotNull())
    }.flowOn(Dispatchers.IO)

    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch(start = CoroutineStart.LAZY) {
        for (event in updates) {
            synchronized(lock) {
                val previous = snapshot()
                if (event.kind == FrameworkEventKind.PROFILES_SYNCED && previous.firstOrNull()?.kind == event.kind) {
                    return@synchronized
                }
                val recent = (listOf(event) + previous).take(LIMIT)
                prefs.edit().putString(KEY, Json.encodeToString(recent)).apply()
                entries.value = recent
            }
        }
    }

    fun record(kind: FrameworkEventKind, count: Int = 0, remaining: Int = 0) {
        enqueue(FrameworkEvent(System.currentTimeMillis(), kind, count, remaining))
    }

    fun recordReloadFailure(stage: ReloadFailureStage, pending: Int) {
        enqueue(FrameworkEvent(System.currentTimeMillis(), FrameworkEventKind.RELOAD_FAILED,
            remaining = pending, reloadFailureStage = stage))
    }

    fun recordReloads(details: List<FrameworkReloadDetail>, appsAwaitingRetry: Int) {
        if (details.isEmpty()) return
        val recorded = details.sortedByDescending { it.outcome.needsRetry }.take(RELOAD_DETAIL_LIMIT)
        enqueue(FrameworkEvent(
            timeMillis = System.currentTimeMillis(),
            kind = FrameworkEventKind.RELOAD_RESULT,
            count = details.count { it.outcome == FrameworkReloadOutcome.SUCCEEDED },
            remaining = appsAwaitingRetry,
            reloadDetails = recorded,
            omittedReloadDetails = details.size - recorded.size,
        ))
    }

    private fun enqueue(event: FrameworkEvent) {
        updates.trySend(event)
        worker.start()
    }

    fun snapshot(): List<FrameworkEvent> = synchronized(lock) {
        entries.value ?: load().also { entries.value = it }
    }

    private fun load(): List<FrameworkEvent> = try {
        prefs.getString(KEY, null)?.let { Json.decodeFromString<List<FrameworkEvent>>(it).take(LIMIT) }.orEmpty()
    } catch (_: SerializationException) {
        emptyList()
    }

    companion object {
        private const val LIMIT = 64
        private const val RELOAD_DETAIL_LIMIT = 12
        const val KEY = "framework_activity"
    }
}
