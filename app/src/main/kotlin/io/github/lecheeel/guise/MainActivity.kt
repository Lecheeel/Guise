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
import io.github.lecheeel.guise.update.UpdateChecks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    private val pendingScopeRequests by inject<PendingScopeRequests>()
    private val updateChecks by inject<UpdateChecks>()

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
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(3_000)
                updateChecks.state.map { it.automatic }.distinctUntilChanged().collectLatest { enabled ->
                    if (enabled) updateChecks.check(automatic = true)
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
