package io.github.lecheeel.guise.ui.compontent

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.LocalNavHostController

@Composable
fun ArrowBackButton(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onBack: (() -> Unit)? = null,
) {
    val navHostController = LocalNavHostController.current
    IconButton(
        modifier = modifier,
        enabled = enabled,
        onClick = {
            if (navHostController.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
                if (onBack != null) onBack() else navHostController.popBackStack()
            }
        },
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.navigate_back))
    }
}
