package io.github.lecheeel.guise.update

import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import androidx.core.content.FileProvider
import io.github.lecheeel.guise.BuildConfig
import java.io.File

internal class UpdateFileProvider : FileProvider()

internal class UpdateDownloads(private val context: Context) {
    private val verifier = ReleaseApkVerifier(context.packageManager, BuildConfig.RELEASE_CERTIFICATE_SHA256)
    private val queue = UpdateDownloadQueue(
        AndroidUpdateDownloadTransport(context),
        AtomicFile(File(context.noBackupFilesDir, "update-download.json")),
        context.cacheDir,
        BuildConfig.VERSION_CODE.toLong(),
        verify = { file, offer -> verifier.verifyArchive(file, context.packageName, offer, requireInstallable(offer)) },
    )

    suspend fun state(): UpdateDownload? = queue.state()

    suspend fun start(offer: UpdateOffer) = queue.start(offer, ::requireInstallable)

    suspend fun retry() = queue.retry(::requireInstallable)

    suspend fun cancel() = queue.cancel()

    suspend fun completed(id: Long) = queue.completed(id)

    suspend fun installer(): Intent {
        val verified = queue.readyArchive(::requireInstallable)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.update-files", verified)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun requireInstallable(offer: UpdateOffer): Long {
        check(!BuildConfig.DEBUG)
        val code = verifier.installedCode(context.packageName)
        require(offer.versionCode > code)
        return code
    }
}
