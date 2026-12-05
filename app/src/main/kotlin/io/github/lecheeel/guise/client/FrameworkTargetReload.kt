package io.github.lecheeel.guise.client

import android.util.Log
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.HotReloadResult
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

@Serializable
internal enum class FrameworkReloadOutcome {
    SUCCEEDED, FAILED, UNSUPPORTED, IN_PROGRESS, PROCESS_DIED, TIMED_OUT, REQUEST_FAILED;

    val needsRetry: Boolean get() = this != SUCCEEDED && this != PROCESS_DIED
}

@Serializable
internal data class FrameworkReloadDetail(val processName: String, val pid: Int, val outcome: FrameworkReloadOutcome) {
    fun matches(query: String): Boolean = processName.contains(query, ignoreCase = true) || pid.toString() == query
}

internal data class FrameworkTargetReload(val target: HookedTarget, val reply: Result<HotReloadResult?>) {
    val outcome: FrameworkReloadOutcome = when {
        reply.isFailure -> FrameworkReloadOutcome.REQUEST_FAILED
        else -> when (reply.getOrNull()?.status()) {
            HotReloadResult.Status.SUCCEEDED -> FrameworkReloadOutcome.SUCCEEDED
            HotReloadResult.Status.FAILED -> FrameworkReloadOutcome.FAILED
            HotReloadResult.Status.UNSUPPORTED -> FrameworkReloadOutcome.UNSUPPORTED
            HotReloadResult.Status.IN_PROGRESS -> FrameworkReloadOutcome.IN_PROGRESS
            HotReloadResult.Status.PROCESS_DIED -> FrameworkReloadOutcome.PROCESS_DIED
            null -> FrameworkReloadOutcome.TIMED_OUT
        }
    }

    fun detail() = FrameworkReloadDetail(target.processName.take(256), target.pid, outcome)
}

internal suspend fun requestFrameworkReload(service: XposedService, target: HookedTarget, timeoutMillis: Long): FrameworkTargetReload {
    val reply: Result<HotReloadResult?> = try {
        Result.success(withTimeoutOrNull(timeoutMillis) {
            val deferred = CompletableDeferred<HotReloadResult>()
            service.hotReloadModule(target, null) { _, result -> deferred.complete(result) }
            deferred.await()
        })
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w("GuiseService", "Could not request profile reload for ${target.processName}", error)
        Result.failure(error)
    }
    return FrameworkTargetReload(target, reply)
}
