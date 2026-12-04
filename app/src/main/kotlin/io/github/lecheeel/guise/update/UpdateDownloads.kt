package io.github.lecheeel.guise.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.lecheeel.guise.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileNotFoundException

internal class UpdateFileProvider : FileProvider()

internal data class UpdateDownload(val offer: UpdateOffer, val state: DownloadState)

internal sealed interface DownloadState {
    data class InProgress(val bytes: Long, val paused: Boolean) : DownloadState
    data object Ready : DownloadState
    data object Failed : DownloadState
}

internal class UpdateDownloads(private val context: Context) {
    private val downloads by lazy { context.getSystemService(DownloadManager::class.java) }
    private val journal = AtomicFile(File(context.noBackupFilesDir, "update-download.json"))
    private val cache = File(context.cacheDir, "verified-updates")
    private val mutex = Mutex()
    private val verifier = ReleaseApkVerifier(context.packageManager, BuildConfig.RELEASE_CERTIFICATE_SHA256)

    suspend fun state(): UpdateDownload? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val pending = read() ?: return@withLock null
            if (pending.offer.versionCode <= BuildConfig.VERSION_CODE) {
                remove(pending)
                return@withLock null
            }
            UpdateDownload(pending.offer, downloadId(pending)?.let(::managerState) ?: DownloadState.Failed)
        }
    }

    suspend fun start(offer: UpdateOffer) = withContext(Dispatchers.IO) {
        mutex.withLock {
            requireInstallable(offer)
            check(read() == null) { "An update download is already tracked" }
            val request = DownloadManager.Request(offer.downloadUrl.toUri())
                .setTitle(offer.apk.file)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setMimeType("application/octet-stream")
                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "${offer.apk.file}.download")
            @Suppress("DEPRECATION") // Android 10+ already hides app-specific destinations from Downloads.
            request.setVisibleInDownloadsUi(false)
            val pending = PendingDownload(offer)
            // Record the offer first so the queued download can be recovered after process death.
            write(pending)
            try {
                write(pending.copy(id = downloads.enqueue(request)))
            } catch (error: Exception) {
                remove(pending)
                throw error
            }
        }
    }

    suspend fun cancel() = withContext(Dispatchers.IO) {
        mutex.withLock { read()?.let(::remove) }
    }

    suspend fun installer(): Intent = withContext(Dispatchers.IO) {
        mutex.withLock {
            val pending = checkNotNull(read())
            val offer = pending.offer
            val installedCode = requireInstallable(offer)
            val id = checkNotNull(downloadId(pending))
            check(managerState(id) == DownloadState.Ready)
            check(cache.isDirectory || cache.mkdirs() || cache.isDirectory)
            val verified = verifiedFile(offer)
            val staging = stagingFile(offer)
            try {
                ParcelFileDescriptor.AutoCloseInputStream(downloads.openDownloadedFile(id)).use { input ->
                    staging.outputStream().use { output -> input.copyVerifiedUpdate(output, offer.apk) }
                }
                verifier.verifyArchive(staging, context.packageName, offer, installedCode)
                check(staging.renameTo(verified)) { "Could not stage the verified APK" }
            } catch (error: IllegalArgumentException) {
                downloads.remove(id)
                verified.delete()
                throw error
            } finally {
                staging.delete()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.update-files", verified)
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun requireInstallable(offer: UpdateOffer): Long {
        check(!BuildConfig.DEBUG)
        val code = verifier.installedCode(context.packageName)
        require(offer.versionCode > code)
        return code
    }

    private fun managerState(id: Long): DownloadState = downloads.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
        if (!cursor.moveToFirst()) return@use DownloadState.Failed
        val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
        when (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
            DownloadManager.STATUS_SUCCESSFUL -> DownloadState.Ready
            DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> DownloadState.InProgress(bytes, paused = false)
            DownloadManager.STATUS_PAUSED -> DownloadState.InProgress(bytes, paused = true)
            else -> DownloadState.Failed
        }
    }

    private fun downloadId(pending: PendingDownload): Long? {
        pending.id?.let { return it }
        return downloads.query(DownloadManager.Query()).use { cursor ->
            val uriColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)
            val idColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            while (cursor.moveToNext()) {
                if (cursor.getString(uriColumn) == pending.offer.downloadUrl) return@use cursor.getLong(idColumn)
            }
            null
        }
    }

    private fun read(): PendingDownload? = try {
        releaseJson.decodeFromString(journal.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        null
    }

    private fun write(download: PendingDownload) {
        val output = journal.startWrite()
        try {
            output.write(releaseJson.encodeToString(download).encodeToByteArray())
            journal.finishWrite(output)
        } catch (error: Exception) {
            journal.failWrite(output)
            throw error
        }
    }

    private fun remove(download: PendingDownload) {
        downloadId(download)?.let { downloads.remove(it) }
        verifiedFile(download.offer).delete()
        stagingFile(download.offer).delete()
        journal.delete()
    }

    private fun verifiedFile(offer: UpdateOffer) = File(cache, "update-${offer.versionCode}.apk")

    private fun stagingFile(offer: UpdateOffer) = File(context.cacheDir, "update-${offer.versionCode}.part.apk")

    @Serializable
    private data class PendingDownload(val offer: UpdateOffer, val id: Long? = null)

    private companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
