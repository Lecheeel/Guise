package io.github.lecheeel.guise.ui.screen.profile.components

import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LiveData
import io.github.lecheeel.guise.data.repository.profile.TemplateQrFrameReader
import java.util.concurrent.Executors

@Composable
internal fun TemplateQrCamera(modifier: Modifier = Modifier, onCode: (String) -> Unit, onFailure: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val deliver by rememberUpdatedState(onCode)
    val fail by rememberUpdatedState(onFailure)
    var view by remember { mutableStateOf<PreviewView?>(null) }
    var streaming by remember { mutableStateOf(false) }

    DisposableEffect(view, lifecycleOwner) {
        val display = view ?: return@DisposableEffect onDispose {}
        val main = ContextCompat.getMainExecutor(context)
        val worker = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context.applicationContext)
        val preview = Preview.Builder().build().also { it.surfaceProvider = display.surfaceProvider }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder().setResolutionStrategy(
                    ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                ).build(),
            )
            .build()
        val reader = TemplateQrFrameReader()
        var lastFrame = 0L
        var disposed = false
        var provider: ProcessCameraProvider? = null
        var cameraState: LiveData<CameraState>? = null
        display.previewStreamState.observe(lifecycleOwner) { state -> streaming = state == PreviewView.StreamState.STREAMING }
        analysis.setAnalyzer(worker) { image ->
            try {
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrame >= 100) {
                    lastFrame = now
                    val plane = image.planes.first()
                    reader.read(plane.buffer, image.width, image.height, plane.rowStride, plane.pixelStride)?.let { text ->
                        main.execute { if (!disposed) deliver(text) }
                    }
                }
            } finally {
                image.close()
            }
        }
        future.addListener({
            if (!disposed) {
                try {
                    val current = future.get()
                    provider = current
                    val camera = current.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    val states = camera.cameraInfo.cameraState
                    cameraState = states
                    states.observe(lifecycleOwner) { state ->
                        if (state.error != null && !disposed) fail()
                    }
                } catch (_: Exception) {
                    fail()
                }
            }
        }, main)
        onDispose {
            disposed = true
            display.previewStreamState.removeObservers(lifecycleOwner)
            cameraState?.removeObservers(lifecycleOwner)
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            worker.shutdown()
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                PreviewView(it).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                }.also { preview -> view = preview }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (!streaming) CircularProgressIndicator()
    }
}
