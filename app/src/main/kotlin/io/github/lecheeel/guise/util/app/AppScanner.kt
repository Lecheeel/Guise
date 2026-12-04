package io.github.lecheeel.guise.util.app

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmapOrNull
import com.highcapable.betterandroid.system.extension.component.getPackageInfoOrNull
import com.highcapable.betterandroid.system.extension.component.versionCodeCompat
import io.github.lecheeel.guise.util.isSystemApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppScanner(
    private val context: Context,
    private val excludedPackages: Set<String> = emptySet(),
) {
    private val packageManager = context.packageManager
    private data class LabelKey(val packageName: String, val lastUpdateTime: Long, val locales: String)
    private data class IconKey(val packageName: String, val lastUpdateTime: Long, val size: Int)

    private val labels = LruCache<LabelKey, String>(1024)
    private val icons = object : LruCache<IconKey, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: IconKey, value: Bitmap): Int = value.allocationByteCount
    }

    suspend fun scanAppsAsUser(scanMode: ScanMode = ScanMode.ALL): List<App> = withContext(Dispatchers.IO) {
        val locales = context.resources.configuration.locales.toLanguageTags()
        packageManager.getInstalledPackages(0).asSequence()
            .filter { it.packageName !in excludedPackages && scanMode.includes(it) }
            .mapNotNull { createApp(it, locales) }
            .toList()
    }

    fun getAppAsUser(packageName: String): App? = packageManager.getPackageInfoOrNull(packageName)?.let {
        createApp(it, context.resources.configuration.locales.toLanguageTags())
    }

    suspend fun loadIcon(app: App, size: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = IconKey(app.packageName, app.lastUpdateTime, size)
        icons.get(key) ?: try {
            packageManager.getApplicationIcon(app.packageName).toBitmapOrNull(size, size)
                ?.also { icons.put(key, it) }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun createApp(info: PackageInfo, locales: String): App? {
        val application = info.applicationInfo ?: return null
        val key = LabelKey(info.packageName, info.lastUpdateTime, locales)
        val name = labels.get(key) ?: application.loadLabel(packageManager).toString().also { labels.put(key, it) }
        return App(
            name = name,
            packageName = info.packageName,
            versionName = info.versionName.orEmpty(),
            versionCode = info.versionCodeCompat,
            dataDir = application.dataDir,
            isSystemApp = application.isSystemApp,
            lastUpdateTime = info.lastUpdateTime,
        )
    }

    enum class ScanMode {
        ALL, SYSTEM, USER;

        internal fun includes(packageInfo: PackageInfo): Boolean = when (this) {
            ALL -> true
            SYSTEM -> packageInfo.isSystemApp
            USER -> !packageInfo.isSystemApp
        }
    }
}
