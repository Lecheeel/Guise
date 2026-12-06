package io.github.lecheeel.guise.hook.profile

import kotlinx.serialization.Serializable
import java.io.File

@Serializable
enum class CameraMediaType { IMAGE, VIDEO }

@Serializable
data class VirtualCameraSession(
    val packageName: String,
    val mediaId: String? = null,
    val mediaType: CameraMediaType = CameraMediaType.IMAGE,
) {
    init {
        require(AppScope.supports(packageName) && packageName.matches(PACKAGE_NAME))
        require(mediaId == null || mediaId.matches(MEDIA_ID))
        require(mediaId != null || mediaType == CameraMediaType.IMAGE)
    }

    val remoteFile: String? get() = mediaId?.let { mediaFileName(it, mediaType) }

    companion object {
        const val SELECTION_PREFERENCES = "guise.virtual-camera"
        const val SELECTION_TARGET = "target"
        const val SYSTEM_BACKEND = "system_backend"
        private val PACKAGE_NAME = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*")
        private val MEDIA_ID = Regex("[a-f0-9]{32}")
        private const val DIRECTORY = "virtual-camera"

        fun localMedia(noBackupDir: File, id: String, type: CameraMediaType): File =
            File(File(noBackupDir, DIRECTORY), mediaFileName(id, type))

        private fun mediaFileName(id: String, type: CameraMediaType): String {
            require(id.matches(MEDIA_ID))
            val suffix = if (type == CameraMediaType.IMAGE) "jpg" else "video"
            return "guise-camera-$id.$suffix"
        }
    }
}
