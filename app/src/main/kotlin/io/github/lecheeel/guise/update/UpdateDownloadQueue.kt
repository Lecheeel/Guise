package io.github.lecheeel.guise.update

import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.UUID

internal data class UpdateDownload(val offer: UpdateOffer, val state: DownloadState, val sourceNumber: Int)

internal sealed interface DownloadState {
    data class InProgress(val bytes: Long, val paused: Boolean) : DownloadState
    data object Ready : DownloadState
    data object Failed : DownloadState
}

internal interface UpdateDownloadTransport {
    fun enqueue(source: UpdateSource, title: String, destination: String): Long
    fun findId(source: UpdateSource, title: String, destination: String): Long?
    fun state(id: Long): DownloadState
    fun open(id: Long): InputStream
    fun remove(id: Long)
}

internal class UpdateDownloadQueue(
    private val transport: UpdateDownloadTransport,
    private val journal: AtomicFile,
    private val cache: File,
    private val installedCode: Long,
    private val verify: (File, UpdateOffer) -> Unit,
) {
    private val mutex = Mutex()

    suspend fun state(): UpdateDownload? = withContext(Dispatchers.IO) {
        mutex.withLock { current()?.let { advance(it) } }
    }

    suspend fun start(offer: UpdateOffer, requireInstallable: (UpdateOffer) -> Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            requireInstallable(offer)
            check(current() == null) { "An update download is already tracked" }
            val pending = PendingDownload(offer, token = UUID.randomUUID().toString())
            write(pending)
            advance(pending)
        }
    }

    suspend fun retry(requireInstallable: (UpdateOffer) -> Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val previous = checkNotNull(current())
            check(previous.sourceIndex >= previous.offer.sources.size)
            requireInstallable(previous.offer)
            val pending = PendingDownload(previous.offer, token = UUID.randomUUID().toString())
            write(pending)
            advance(pending)
        }
    }

    suspend fun cancel() = withContext(Dispatchers.IO) {
        mutex.withLock { read()?.let(::remove) }
    }

    suspend fun completed(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val pending = current() ?: return@withLock
            if (id == downloadId(pending)) advance(pending)
        }
    }

    suspend fun readyArchive(requireInstallable: (UpdateOffer) -> Long): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            val pending = checkNotNull(current())
            requireInstallable(pending.offer)
            check(advance(pending).state == DownloadState.Ready)
            verifiedFile(pending.offer)
        }
    }

    private suspend fun advance(initial: PendingDownload): UpdateDownload {
        var pending = initial
        val sources = pending.offer.sources
        val verified = verifiedFile(pending.offer)
        while (pending.sourceIndex in sources.indices) {
            val number = pending.sourceIndex + 1
            if (pending.verified && verified.isFile && verified.length() == pending.offer.apk.bytes) {
                return UpdateDownload(pending.offer, DownloadState.Ready, number)
            }

            val id = downloadId(pending) ?: enqueue(pending, sources[pending.sourceIndex])
            if (id != null) {
                if (pending.id == null) {
                    pending = pending.copy(id = id)
                    write(pending)
                }
                when (val state = transport.state(id)) {
                    is DownloadState.InProgress -> return UpdateDownload(pending.offer, state, number)
                    DownloadState.Ready -> if (stage(id, pending.offer, verified)) {
                        write(pending.copy(verified = true))
                        return UpdateDownload(pending.offer, DownloadState.Ready, number)
                    }
                    DownloadState.Failed -> Unit
                }
                // Remove the old attempt while it is still journaled. A restart then sees it as missing.
                transport.remove(id)
            }
            verified.delete()
            pending = pending.copy(id = null, sourceIndex = number, verified = false)
            write(pending)
        }
        return UpdateDownload(pending.offer, DownloadState.Failed, sources.size)
    }

    private fun enqueue(pending: PendingDownload, source: UpdateSource): Long? = try {
        transport.enqueue(source, pending.offer.apk.file, pending.destination)
    } catch (error: Exception) {
        Log.w(TAG, "Could not start update source ${pending.sourceIndex + 1}", error)
        downloadId(pending)
    }

    private suspend fun stage(id: Long, offer: UpdateOffer, verified: File): Boolean {
        val staging = stagingFile(offer)
        return try {
            val parent = checkNotNull(verified.parentFile)
            check(parent.isDirectory || parent.mkdirs() || parent.isDirectory)
            transport.open(id).use { input -> staging.outputStream().use { input.copyVerifiedUpdate(it, offer.apk) } }
            verify(staging, offer)
            check(staging.renameTo(verified)) { "Could not stage the verified APK" }
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Update source did not provide an installable archive", error)
            false
        } finally {
            staging.delete()
        }
    }

    private fun downloadId(pending: PendingDownload): Long? {
        val source = pending.offer.sources.getOrNull(pending.sourceIndex) ?: return null
        return pending.id ?: transport.findId(source, pending.offer.apk.file, pending.destination)
    }

    private fun current(): PendingDownload? = read()?.takeIf { pending ->
        (pending.offer.versionCode > installedCode).also { if (!it) remove(pending) }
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
        downloadId(download)?.let(transport::remove)
        verifiedFile(download.offer).delete()
        stagingFile(download.offer).delete()
        journal.delete()
    }

    private fun verifiedFile(offer: UpdateOffer) = File(cache, "verified-updates/update-${offer.versionCode}.apk")
    private fun stagingFile(offer: UpdateOffer) = File(cache, "update-${offer.versionCode}.part.apk")

    @Serializable
    private data class PendingDownload(
        val offer: UpdateOffer,
        val id: Long? = null,
        val token: String? = null,
        val sourceIndex: Int = 0,
        val verified: Boolean = false,
    ) {
        val destination get() = token?.let { "guise-update-$it-$sourceIndex.download" } ?: "${offer.apk.file}.download"
    }

    private companion object {
        const val TAG = "GuiseUpdate"
    }
}
