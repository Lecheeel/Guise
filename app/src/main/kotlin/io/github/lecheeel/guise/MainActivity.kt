package io.github.lecheeel.guise

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.ui.GuiseApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    private val pendingScopeRequests by inject<PendingScopeRequests>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GuiseApp()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                FrameworkClient.synchronizedServiceState.filterNotNull().collect {
                    withContext(Dispatchers.IO) { pendingScopeRequests.onFrameworkAvailable() }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // OEM app visibility settings can change while Guise is in the background.
        AppsStore.invalidateCatalog()
    }
}
