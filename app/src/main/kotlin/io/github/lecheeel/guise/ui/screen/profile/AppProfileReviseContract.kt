package io.github.lecheeel.guise.ui.screen.profile

/**
 * AppProfileRevise Actions emitted from the UI Layer
 * passed to the coordinator to handle
 **/
data class AppProfileReviseActions(
    val onClearAll: () -> Unit = {},
    val onRestart: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onClearData: () -> Unit = {},
    val onCopyToClipboard: () -> Unit = {},
    val onImportFromClipboard: () -> Unit = {},
)
