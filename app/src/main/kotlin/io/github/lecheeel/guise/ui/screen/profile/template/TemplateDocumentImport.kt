package io.github.lecheeel.guise.ui.screen.profile.template

import android.content.ContentResolver
import android.net.Uri
import android.os.Parcelable
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateLink
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateQr
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.data.repository.profile.TemplateQrResult
import io.github.lecheeel.guise.data.repository.profile.assembleTemplateQr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize

internal enum class TemplateImportType { FILE, LINK, QR_IMAGE }

@Parcelize
internal data class TemplateImport(val type: TemplateImportType, val values: List<String>) : Parcelable {
    constructor(type: TemplateImportType, value: String) : this(type, listOf(value))
}

/** Loads one input into the library session. A null result means QR pages are still pending. */
internal suspend fun TemplateLibraryModel.readImport(
    request: TemplateImport,
    resolver: ContentResolver,
): List<ProfileTemplate>? = when (request.type) {
    TemplateImportType.LINK -> ProfileTemplateLink().read(request.values.single())
    TemplateImportType.FILE -> withContext(Dispatchers.IO) {
        val uri = Uri.parse(request.values.single())
        checkNotNull(resolver.openInputStream(uri)).use(ProfileTemplateTransfer::read)
    }
    TemplateImportType.QR_IMAGE -> {
        val previous = qrParts
        val result = withContext(Dispatchers.IO) {
            val images = request.values.asSequence().map { value ->
                ensureActive()
                ProfileTemplateQr.read { checkNotNull(resolver.openInputStream(Uri.parse(value))) }
            }
            assembleTemplateQr(images, previous)
        }
        when (result) {
            is TemplateQrResult.Complete -> {
                qrParts = null
                listOf(result.template)
            }
            is TemplateQrResult.Incomplete -> {
                qrParts = result.parts
                null
            }
        }
    }
}
