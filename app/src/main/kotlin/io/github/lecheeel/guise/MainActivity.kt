package io.github.lecheeel.guise

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.screen.startup.StartupAccess
import io.github.lecheeel.guise.ui.screen.startup.StartupSetup
import io.github.lecheeel.guise.ui.screen.startup.StartupSetupModel
import io.github.lecheeel.guise.update.UpdateChecks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    private val pendingScopeRequests by inject<PendingScopeRequests>()
    private val updateChecks by inject<UpdateChecks>()
    private val startupAccess by inject<StartupAccess>()
    private val startup by viewModels<StartupSetupModel> {
        viewModelFactory { initializer { StartupSetupModel(startupAccess) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            if (startup.admitted) GuiseApp() else StartupSetup(this, startup)
        }
        lifecycleScope.launch {
            snapshotFlow { startup.admitted }.first { it }
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    FrameworkClient.synchronizedServiceState.filterNotNull().collect {
                        withContext(Dispatchers.IO) { pendingScopeRequests.onFrameworkAvailable() }
                    }
                }
                launch {
                    delay(3_000)
                    updateChecks.state.map { it.automatic }.distinctUntilChanged().collectLatest { enabled ->
                        if (enabled) updateChecks.check(automatic = true)
                    }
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
