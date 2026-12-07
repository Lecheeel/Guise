package io.github.lecheeel.guise.data.camera

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class RootCameraBackend(context: Context) {
    class Status(session: VirtualCameraSession, pid: Int) {
        val session = session
        val pid = pid
    }

    private class Operation(session: VirtualCameraSession, uid: Int, media: File?, val options: CameraSystemOptions) {
        val session = session
        val uid = uid
        val media = media
        val ready = CompletableDeferred<Unit>()
        val stop = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
    }

    private val context = context
    private val lock = Any()
    private var operation: Operation? = null
    private val mutableStatus = MutableStateFlow<Status?>(null)
    val status = mutableStatus.asStateFlow()
    val available = Build.FINGERPRINT in SUPPORTED_FIRMWARE &&
        context.assets.list(ASSET_DIRECTORY).orEmpty().toSet().containsAll(ASSETS)
    val usesMediaTekIsp = Build.FINGERPRINT == K50_FIRMWARE

    suspend fun start(session: VirtualCameraSession, uid: Int, media: File?, options: CameraSystemOptions) {
        check(available) { "This firmware does not have a system camera backend" }
        val work = synchronized(lock) {
            check(operation == null) { "The system camera backend is already starting or running" }
            Operation(session, uid, media, options).also { operation = it }
        }
        try {
            context.startForegroundService(Intent(context, RootCameraService::class.java))
        } catch (error: Exception) {
            synchronized(lock) { if (operation === work) operation = null }
            throw error
        }
        try {
            withTimeout(25_000) { work.ready.await() }
        } catch (error: Exception) {
            work.stop.complete(Unit)
            throw error
        }
    }

    suspend fun stop(): Boolean {
        val work = synchronized(lock) { operation } ?: return false
        work.stop.complete(Unit)
        withTimeout(22_000) { work.done.await() }
        return true
    }

    suspend fun serve() {
        val work = synchronized(lock) { operation } ?: return
        var failure: Exception? = null
        try {
            runSession(work)
        } catch (error: Exception) {
            failure = error
            work.ready.completeExceptionally(error)
            if (error is CancellationException) throw error
            Log.w(TAG, "System camera session stopped", error)
        } finally {
            work.ready.completeExceptionally(IllegalStateException("The system camera session ended"))
            synchronized(lock) {
                if (operation === work) {
                    mutableStatus.value = null
                    operation = null
                }
            }
            if (failure != null) work.done.completeExceptionally(failure) else work.done.complete(Unit)
        }
    }

    private suspend fun runSession(work: Operation) = coroutineScope {
        val assets = File(context.codeCacheDir, ASSET_DIRECTORY)
        check(assets.isDirectory || assets.mkdirs()) { "Cannot create system camera asset directory" }
        for (name in ASSETS) {
            context.assets.open("$ASSET_DIRECTORY/$name").use { input ->
                File(assets, name).outputStream().use { output -> input.copyTo(output) }
            }
        }

        var process: Process? = null
        try {
            check(!work.stop.isCompleted) { "The camera start was cancelled" }
            val command = listOf(
                File(assets, "run-session.sh").path, assets.path,
                if (work.options.global) "*" else work.session.packageName,
                work.uid.toString(), context.applicationInfo.sourceDir, work.media?.path.orEmpty(),
                work.session.mediaType.name,
                work.options.geometry.toString(), work.options.videoSize.toString(),
            ).joinToString(" ", transform = ::shellQuote)
            val child = ProcessBuilder("su", "-c", "exec /system/bin/sh $command")
                .redirectErrorStream(true).start().also { process = it }
            val cameraPid = CompletableDeferred<Int>()
            launch(Dispatchers.IO) {
                child.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val pid = line.takeIf { it.startsWith("CAMERA_PID=") }
                            ?.substringAfter('=')?.toIntOrNull()?.takeIf { it > 0 }
                        if (pid != null) cameraPid.complete(pid) else Log.w(TAG, line)
                    }
                }
                cameraPid.completeExceptionally(IllegalStateException("CameraService did not start"))
            }
            val pid = withTimeout(16_000) { cameraPid.await() }
            if (!work.stop.isCompleted) {
                mutableStatus.value = Status(work.session, pid)
                work.ready.complete(Unit)
            }
            while (!work.stop.isCompleted && child.isAlive) delay(100)
            check(work.stop.isCompleted) { "CameraService exited during a system camera session" }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                process?.let { child ->
                    try {
                        child.outputStream.close()
                    } catch (error: IOException) {
                        Log.d(TAG, "Camera session pipe closed", error)
                    }
                    if (!child.waitFor(14, TimeUnit.SECONDS)) {
                        child.destroy()
                        check(child.waitFor(4, TimeUnit.SECONDS)) { "CameraService recovery timed out" }
                    }
                    check(child.exitValue() == 0) { "CameraService did not shut down normally" }
                }
            }
        }
    }

    private fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    private companion object {
        const val TAG = "GuiseRootCamera"
        const val ASSET_DIRECTORY = "root-camera"
        const val K50_FIRMWARE = "Redmi/rubens/rubens:14/UP1A.231005.007/OS2.0.10.0.ULNCNXM:user/release-keys"
        val SUPPORTED_FIRMWARE = setOf(
            K50_FIRMWARE,
            "Xiaomi/star/star:14/UKQ1.240624.001/OS2.0.7.0.UKACNXM:user/release-keys",
        )
        val ASSETS = listOf(
            "libguise_camera_diag.so", "libguise_camera_isp.so",
            "camera-service-probe-launcher", "run-session.sh",
        )
    }
}
