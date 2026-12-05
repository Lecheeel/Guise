package io.github.lecheeel.guise.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI

internal const val RELEASES_URL = "https://github.com/Lecheeel/Guise/releases"
internal const val RELEASES_API = "https://api.github.com/repos/Lecheeel/Guise/releases"
internal const val RELEASE_PACKAGE = "io.github.lecheeel.guise"
private val versionPattern = Regex("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[0-9A-Za-z.-]+)?")
private val digestPattern = Regex("[0-9a-f]{64}")
private val releaseAbis = setOf("arm64-v8a", "armeabi-v7a", "x86")
private const val MAX_APK_BYTES = 512L * 1024 * 1024
internal const val MANIFEST_FILE = "release-manifest.json"
internal val releaseJson = Json { ignoreUnknownKeys = true }

internal fun releaseVersion(tag: String): String? =
    tag.takeIf { it.startsWith('v') }?.drop(1)?.takeIf(versionPattern::matches)

@Serializable
internal data class GithubRelease(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<GithubAsset>,
) {
    val version: String? get() = releaseVersion(tag)

    fun providesManifest(): Boolean = !draft && version != null &&
        prerelease == ('-' in tag) && assets.any { it.name == MANIFEST_FILE }

    fun manifestUrl(): String = "$RELEASES_URL/download/$tag/$MANIFEST_FILE"
}

@Serializable
internal data class GithubAsset(val name: String, val size: Long, val id: Long? = null)

@Serializable
internal data class ReleaseManifest(
    val version: String,
    @SerialName("version_code") val versionCode: Long,
    @SerialName("certificate_sha256") val certificate: String,
    val apks: List<ReleaseApk>,
    @SerialName("package_name") val packageName: String? = null,
) {
    fun verifyAgainst(release: GithubRelease, certificatePin: String) {
        require(release.providesManifest() && version == release.version)
        verifyMetadata(certificatePin)
        apks.forEach { apk ->
            require(release.assets.singleOrNull { it.name == apk.file }?.size == apk.bytes)
        }
    }

    fun verifyMetadata(certificatePin: String) {
        require(versionPattern.matches(version) && versionCode > 0)
        require(certificate == certificatePin)
        require(apks.isNotEmpty() && apks.distinctBy(ReleaseApk::abi).size == apks.size)
        apks.forEach { apk ->
            require(apk.abi in releaseAbis && apk.bytes in 1..MAX_APK_BYTES && digestPattern.matches(apk.sha256))
            require(apk.certificate == certificatePin && apk.file == "Guise-$version-${apk.abi}.apk")
            require(apk.downloadUrls.size <= 5 && apk.downloadUrls.all(::isDownloadUrl))
        }
    }

    fun selectApk(supportedAbis: List<String>, installedAbi: String?): ReleaseApk? {
        val preferredOrder = listOfNotNull(installedAbi?.takeIf { it in supportedAbis }) + supportedAbis
        return preferredOrder.firstNotNullOfOrNull { abi -> apks.firstOrNull { it.abi == abi } }
    }
}

@Serializable
internal data class ReleaseApk(
    val abi: String,
    val bytes: Long,
    val sha256: String,
    @SerialName("certificate_sha256") val certificate: String,
    val file: String,
    @SerialName("download_urls") val downloadUrls: List<String> = emptyList(),
)

@Serializable
internal data class UpdateOffer(val version: String, val versionCode: Long, val apk: ReleaseApk, val githubAssetId: Long? = null) {
    val releaseUrl get() = "$RELEASES_URL/tag/v$version"
    val downloadUrl get() = "$RELEASES_URL/download/v$version/${apk.file}"
    val sources: List<UpdateSource> get() = buildList {
        add(UpdateSource(downloadUrl))
        apk.downloadUrls.forEach { add(UpdateSource(it)) }
        githubAssetId?.takeIf { it > 0 }?.let { add(UpdateSource("$RELEASES_API/assets/$it", binaryResponse = true)) }
    }.distinctBy(UpdateSource::url)
}

internal data class UpdateSource(val url: String, val binaryResponse: Boolean = false)

private fun isDownloadUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null && uri.rawFragment == null &&
        (uri.port == -1 || uri.port == 443)
}.getOrDefault(false)

internal sealed interface UpdateCheck {
    data object NoPublishedRelease : UpdateCheck
    data class Current(val version: String) : UpdateCheck
    data class ManualRelease(val version: String) : UpdateCheck
    data class UnsupportedDevice(val version: String) : UpdateCheck
    data class Available(val offer: UpdateOffer) : UpdateCheck
}
