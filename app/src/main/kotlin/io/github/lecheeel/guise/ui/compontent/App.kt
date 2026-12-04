package io.github.lecheeel.guise.ui.compontent

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppScanner
import org.koin.compose.koinInject

@Composable
fun AppListItem(
    app: App,
    modifier: Modifier = Modifier,
    onClick: ((App) -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.colors(),
    detail: String? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    ListItem(
        content = { Text(text = app.name) },
        supportingContent = { Text(text = detail ?: app.packageName) },
        trailingContent = trailing,
        leadingContent = { AppIcon(app) },
        modifier = if (onClick == null) modifier else modifier.clickable { onClick(app) },
        colors = colors
    )
}

@Composable
private fun AppIcon(app: App, scanner: AppScanner = koinInject()) {
    val size = 36.dp
    val pixels = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    val icon by produceState<ImageBitmap?>(null, scanner, app, pixels) {
        value = scanner.loadIcon(app, pixels)?.asImageBitmap()
    }
    val image = icon
    if (image == null) {
        Icon(Icons.Outlined.Apps, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Image(image, contentDescription = null, modifier = Modifier.size(size).clip(MaterialTheme.shapes.small))
    }
}
