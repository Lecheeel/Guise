package io.github.lecheeel.guise.util.app

data class App(
    val name: String,
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val dataDir: String,
    val isSystemApp: Boolean,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
)
