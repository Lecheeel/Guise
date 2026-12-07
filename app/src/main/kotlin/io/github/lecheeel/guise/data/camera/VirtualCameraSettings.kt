package io.github.lecheeel.guise.data.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaExtractor
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.hook.hooker.camera.findCameraVideoTrack
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.lecheeel.guise.hook.store.ModuleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal data class CameraSelection(
    val packageName: String?,
    val mediaId: String?,
    val mediaName: String?,
    val mediaType: CameraMediaType,
    val systemOptions: CameraSystemOptions,
    val backend: CameraBackend,
)

internal enum class CameraBackend { AUTO, SYSTEM, FRAMEWORK }

internal data class CameraSystemOptions(
    val global: Boolean = false,
    val quarterTurns: Int = 0,
    val mirror: Boolean = false,
    val flipVertical: Boolean = false,
    val fit: Boolean = false,
    val videoSize: Int = 1280,
) {
    init {
        require(quarterTurns in 0..3 && videoSize in listOf(640, 960, 1280))
    }

    val geometry: Int get() = quarterTurns + (if (mirror) 4 else 0) +
        (if (flipVertical) 8 else 0) + (if (fit) 16 else 0)
}

internal class VirtualCameraSettings(
    private val context: Context,
    private val store: ModuleStore.Hooker,
    private val root: RootCameraBackend,
) {
    private val prefs = context.getSharedPreferences(VirtualCameraSession.SELECTION_PREFERENCES, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val state = MutableStateFlow(CameraSelection(
        prefs.getString(VirtualCameraSession.SELECTION_TARGET, null), prefs.getString(MEDIA_ID, null), prefs.getString(MEDIA_NAME, null),
        if (prefs.getBoolean(VIDEO, false)) CameraMediaType.VIDEO else CameraMediaType.IMAGE,
        CameraSystemOptions(
            prefs.getBoolean("global", false),
            prefs.getInt("quarter_turns", 0),
            prefs.getBoolean("mirror", false),
            prefs.getBoolean("flip_vertical", false),
            prefs.getBoolean("fit", false),
            prefs.getInt("video_size", 1280),
        ),
        CameraBackend.entries.firstOrNull { it.name == prefs.getString(BACKEND, null) } ?: CameraBackend.AUTO,
    ))
    val selection = state.asStateFlow()
    val systemBackendAvailable get() = root.available
    val systemUsesMediaTekIsp get() = root.usesMediaTekIsp
    val systemStatus = root.status

    suspend fun selectBackend(backend: CameraBackend) = edit {
        check(backend != CameraBackend.SYSTEM || root.available)
        save(state.value.copy(backend = backend))
    }

    suspend fun updateSystemOptions(change: (CameraSystemOptions) -> CameraSystemOptions) = edit {
        check(root.available)
        save(state.value.copy(systemOptions = change(state.value.systemOptions)))
    }

    suspend fun selectTarget(packageName: String?) = edit {
        if (packageName != null) {
            VirtualCameraSession(packageName)
            context.packageManager.getPackageUid(packageName, 0)
        }
        save(state.value.copy(packageName = packageName))
        FrameworkClient.syncCameraSelection(store, context.packageManager)
    }

    suspend fun selectMedia(uri: Uri, type: CameraMediaType) = edit {
        val id = UUID.randomUUID().toString().replace("-", "")
        val destination = localMedia(id, type)
        check(destination.parentFile?.let { it.isDirectory || it.mkdirs() } == true)
        try {
            when (type) {
                CameraMediaType.IMAGE -> saveImage(uri, destination)
                CameraMediaType.VIDEO -> saveVideo(uri, destination)
            }
            replaceMedia(state.value.copy(mediaId = id, mediaName = mediaName(uri), mediaType = type))
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
    }

    suspend fun useTestPattern() = edit {
        replaceMedia(state.value.copy(mediaId = null, mediaName = null, mediaType = CameraMediaType.IMAGE))
    }

    suspend fun start() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val selection = state.value
            check(selection.backend != CameraBackend.SYSTEM || root.available) { "System camera backend unavailable" }
            val useSystem = root.available && selection.backend != CameraBackend.FRAMEWORK
            val global = useSystem && selection.systemOptions.global
            val target = if (global) "com.android.camera" else
                checkNotNull(selection.packageName) { "Choose a camera target first" }
            val uid = context.packageManager.getPackageUid(target, 0)
            val session = VirtualCameraSession(target, selection.mediaId, selection.mediaType)
            val media = selection.mediaId?.let { localMedia(it, selection.mediaType) }
            check(store.configuration.value.virtualCamera == null && root.status.value == null) {
                "The virtual camera is already running"
            }
            if (prefs.getBoolean(VirtualCameraSession.SYSTEM_BACKEND, false) != useSystem) {
                val previous = !useSystem
                check(prefs.edit().putBoolean(VirtualCameraSession.SYSTEM_BACKEND, useSystem).commit())
                val published = FrameworkClient.syncCameraSelection(store, context.packageManager)
                if (useSystem && ModuleStatus.service != null) {
                    if (published == ProfileApplyStatus.WAITING_FOR_FRAMEWORK ||
                        published == ProfileApplyStatus.RELOAD_CONFIRMATION_FAILED
                    ) {
                        prefs.edit().putBoolean(VirtualCameraSession.SYSTEM_BACKEND, previous).commit()
                        error("Could not retire the framework camera configuration")
                    }
                }
            }
            if (useSystem) {
                root.start(session, uid, media, selection.systemOptions)
                return@withLock ProfileApplyStatus.SAVED
            }
            FrameworkClient.setVirtualCamera(
                store, context.packageManager, session, media,
            )
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (root.stop()) ProfileApplyStatus.SAVED
            else FrameworkClient.setVirtualCamera(store, context.packageManager, null)
        }
    }

    suspend fun inspectOutputs() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val packageName = store.configuration.value.virtualCamera?.packageName ?: state.value.packageName
            if (packageName == null) emptyList() else FrameworkClient.inspectCameraOutputs(packageName, context.packageManager)
        }
    }

    private suspend fun edit(change: suspend () -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(store.configuration.value.virtualCamera == null && root.status.value == null) {
                "Stop the virtual camera before editing it"
            }
            change()
        }
    }

    private fun replaceMedia(next: CameraSelection) {
        val previous = state.value
        save(next)
        previous.mediaId?.takeUnless { it == next.mediaId }?.let { localMedia(it, previous.mediaType).delete() }
    }

    private fun save(next: CameraSelection) {
        val options = next.systemOptions
        check(prefs.edit().putString(VirtualCameraSession.SELECTION_TARGET, next.packageName).putString(MEDIA_ID, next.mediaId)
            .putString(BACKEND, next.backend.name)
            .putString(MEDIA_NAME, next.mediaName).putBoolean(VIDEO, next.mediaType == CameraMediaType.VIDEO)
            .putBoolean("global", options.global).putInt("quarter_turns", options.quarterTurns)
            .putBoolean("mirror", options.mirror).putBoolean("flip_vertical", options.flipVertical)
            .putBoolean("fit", options.fit).putInt("video_size", options.videoSize)
            .commit()) { "Could not save camera selection" }
        state.value = next
    }

    private fun localMedia(id: String, type: CameraMediaType): File =
        VirtualCameraSession.localMedia(context.noBackupFilesDir, id, type)

    private fun mediaName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.take(160) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.take(160)

    private fun saveImage(uri: Uri, destination: File) {
        val image = decodeImage(uri)
        try {
            destination.outputStream().use { output ->
                check(image.compress(Bitmap.CompressFormat.JPEG, 92, output)) { "Could not encode camera image" }
            }
        } finally {
            image.recycle()
        }
    }

    private fun saveVideo(uri: Uri, destination: File) {
        val stream = requireNotNull(context.contentResolver.openInputStream(uri))
        stream.use { input ->
            destination.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(destination.absolutePath)
            findCameraVideoTrack(extractor)
        } finally {
            extractor.release()
        }
    }

    private fun decodeImage(uri: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) return decodeModernImage(uri)
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid camera image" }
        val options = BitmapFactory.Options().apply {
            while (longestSide / inSampleSize.coerceAtLeast(1) > MAX_SIDE) {
                inSampleSize = inSampleSize.coerceAtLeast(1) * 2
            }
        }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException("Could not decode camera image")
    }

    @RequiresApi(28)
    private fun decodeModernImage(uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val (width, height) = info.size.run { width to height }
            val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(width, height))
            decoder.setTargetSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private companion object {
        const val BACKEND = "preferred_backend"
        const val MEDIA_ID = "media_id"
        const val MEDIA_NAME = "media_name"
        const val VIDEO = "video"
        const val MAX_SIDE = 1600
    }
}
