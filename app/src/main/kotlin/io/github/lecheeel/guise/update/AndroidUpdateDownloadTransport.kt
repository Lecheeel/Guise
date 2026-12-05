package io.github.lecheeel.guise.update

import android.app.DownloadManager
import android.content.Context
import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri

internal class AndroidUpdateDownloadTransport(private val context: Context) : UpdateDownloadTransport {
    private val manager by lazy { context.getSystemService(DownloadManager::class.java) }

    override fun enqueue(source: UpdateSource, title: String, destination: String): Long {
        val request = DownloadManager.Request(source.url.toUri())
            .setTitle(title)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setMimeType("application/octet-stream")
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, destination)
        if (source.binaryResponse) request.addRequestHeader("Accept", "application/octet-stream")
        @Suppress("DEPRECATION") // Android 10+ already hides app-specific destinations from Downloads.
        request.setVisibleInDownloadsUi(false)
        return manager.enqueue(request)
    }

    override fun findId(source: UpdateSource, title: String, destination: String): Long? =
        manager.query(DownloadManager.Query()).use { cursor ->
            val uriColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)
            val fileColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
            val titleColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
            val idColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            while (cursor.moveToNext()) {
                if (cursor.getString(uriColumn) == source.url && cursor.getString(titleColumn) == title) {
                    // DownloadManager can leave the local URI empty until the file is created.
                    val name = cursor.getString(fileColumn)?.toUri()?.lastPathSegment
                    if (name == null || name == destination) return@use cursor.getLong(idColumn)
                }
            }
            null
        }

    override fun state(id: Long): DownloadState = manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
        if (!cursor.moveToFirst()) return@use DownloadState.Failed
        val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
        when (cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
            DownloadManager.STATUS_SUCCESSFUL -> DownloadState.Ready
            DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> DownloadState.InProgress(bytes, paused = false)
            DownloadManager.STATUS_PAUSED -> DownloadState.InProgress(bytes, paused = true)
            else -> DownloadState.Failed
        }
    }

    override fun open(id: Long) = ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id))

    override fun remove(id: Long) {
        manager.remove(id)
    }
}
