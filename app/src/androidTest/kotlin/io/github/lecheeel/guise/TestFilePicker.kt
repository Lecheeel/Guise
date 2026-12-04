package io.github.lecheeel.guise

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat

internal class TestFilePicker(
    private val source: Uri,
    private val destination: Uri,
    private val nextImages: () -> List<Uri> = { listOf(source) },
) : ActivityResultRegistryOwner {
    override val activityResultRegistry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            val result = when (contract) {
                is ActivityResultContracts.OpenDocument -> Intent().setData(source)
                is ActivityResultContracts.OpenMultipleDocuments -> Intent().apply {
                    val images = nextImages()
                    if (images.isNotEmpty()) {
                        clipData = ClipData.newRawUri("QR test images", images.first()).apply {
                            for (image in images.drop(1)) addItem(ClipData.Item(image))
                        }
                    }
                }
                else -> Intent().setData(destination)
            }
            Handler(Looper.getMainLooper()).post {
                dispatchResult(requestCode, Activity.RESULT_OK, result)
            }
        }
    }
}
