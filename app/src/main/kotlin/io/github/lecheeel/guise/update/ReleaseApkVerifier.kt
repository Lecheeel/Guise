package io.github.lecheeel.guise.update

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

internal class ReleaseApkVerifier(private val packageManager: PackageManager, private val certificatePin: String) {
    @Suppress("DEPRECATION")
    fun installedCode(packageName: String): Long {
        val installed = packageManager.getPackageInfo(packageName, signingFlag)
        require(installed.hasReleaseSigner()) { "Installed application has a different signer" }
        return PackageInfoCompat.getLongVersionCode(installed)
    }

    @Suppress("DEPRECATION")
    fun verifyArchive(file: File, packageName: String, offer: UpdateOffer, installedCode: Long) {
        val parsed = requireNotNull(packageManager.getPackageArchiveInfo(file.absolutePath, signingFlag))
        require(parsed.packageName == packageName) { "Downloaded application has a different package name" }
        require(parsed.versionName == offer.version) { "Downloaded application has a different version name" }
        val downloadedCode = PackageInfoCompat.getLongVersionCode(parsed)
        require(downloadedCode == offer.versionCode && downloadedCode > installedCode) { "Unexpected update version code" }
        require(parsed.hasReleaseSigner()) { "Downloaded application has a different signer" }
        require(apkAbis(file) == setOf(offer.apk.abi)) { "Downloaded application has a different ABI" }
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.hasReleaseSigner(): Boolean {
        val signers = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
        return signers?.singleOrNull()?.toByteArray()?.let { sha256().digest(it).hex() } == certificatePin
    }

    @Suppress("DEPRECATION")
    private val signingFlag: Int
        get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
}

internal fun apkAbis(file: File): Set<String> = ZipFile(file).use { archive ->
    archive.entries().asSequence().map { it.name }
        .filter { it.startsWith("lib/") && it.endsWith(".so") }
        .map { it.removePrefix("lib/").substringBefore('/') }
        .toSet()
}

internal suspend fun InputStream.copyVerifiedUpdate(output: OutputStream, apk: ReleaseApk) {
    val coroutineContext = currentCoroutineContext()
    val digest = sha256()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var bytes = 0L
    while (true) {
        coroutineContext.ensureActive()
        val count = read(buffer)
        if (count == -1) break
        bytes += count
        require(bytes <= apk.bytes) { "Download exceeds the release manifest size" }
        digest.update(buffer, 0, count)
        output.write(buffer, 0, count)
    }
    require(bytes == apk.bytes && digest.digest().hex() == apk.sha256) { "Download does not match the release manifest" }
}

private fun sha256() = MessageDigest.getInstance("SHA-256")

private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
