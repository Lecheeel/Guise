package io.github.lecheeel.guise

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.ui.GuiseApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GuiseApp()
        }
    }

    override fun onStart() {
        super.onStart()
        // OEM app visibility settings can change while Guise is in the background.
        AppsStore.invalidateCatalog()
    }
}
