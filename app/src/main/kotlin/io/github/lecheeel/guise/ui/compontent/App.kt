package io.github.lecheeel.guise.ui.compontent

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppScanner
import org.koin.compose.koinInject

@Composable
fun AppListItem(
    app: App,
    modifier: Modifier = Modifier,
    onClick: ((App) -> Unit)? = null,
    status: String,
    emphasizeStatus: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    ListItem(
        content = { Text(text = app.name) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (app.packageName != app.name) Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (emphasizeStatus) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = trailing ?: if (onClick != null) {
            { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
        } else null,
        leadingContent = { AppIcon(app) },
        modifier = if (onClick == null) modifier else modifier.clickable(role = Role.Button) { onClick(app) },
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
