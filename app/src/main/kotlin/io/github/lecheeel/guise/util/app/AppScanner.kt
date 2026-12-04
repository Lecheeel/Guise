package io.github.lecheeel.guise.util.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmapOrNull
import com.highcapable.betterandroid.system.extension.component.getPackageInfoOrNull
import com.highcapable.betterandroid.system.extension.component.versionCodeCompat
import io.github.lecheeel.guise.util.isSystemApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Locale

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
    private val recentPackages = ArrayDeque<String>(PACKAGE_CHANGE_HISTORY)
    private val packageGeneration = MutableStateFlow(0)
    internal val packageChanges by lazy {
        // PackageManager can omit removed packages from getChangedPackages once they are no longer visible.
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val packageName = intent.data?.schemeSpecificPart ?: return
                val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED && replacing) return
                synchronized(recentPackages) {
                    if (recentPackages.size == PACKAGE_CHANGE_HISTORY) recentPackages.removeFirst()
                    recentPackages.addLast(packageName)
                    packageGeneration.value++
                }
            }
        }
        ContextCompat.registerReceiver(context.applicationContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        packageGeneration.asStateFlow()
    }

    suspend fun scanAppsAsUser(scanMode: ScanMode = ScanMode.ALL): List<App> = withContext(Dispatchers.IO) {
        scan(scanMode, context.resources.configuration.locales.toLanguageTags())
    }

    internal suspend fun refreshCatalog(previous: AppCatalog?): AppCatalog = withContext(Dispatchers.IO) {
        val locales = context.resources.configuration.locales
        val localeTags = locales.toLanguageTags()
        val changeSignal = packageChanges
        val (generation, broadcastPackages) = synchronized(recentPackages) {
            val latest = changeSignal.value
            val sincePrevious = latest - (previous?.packageGeneration ?: latest)
            latest to if (sincePrevious in 0..recentPackages.size) recentPackages.takeLast(sincePrevious) else null
        }
        val sequence = previous?.sequence ?: 0
        val changes = packageManager.getChangedPackages(sequence)
        val reusable = previous?.takeIf { it.localeTags == localeTags && broadcastPackages != null }
        if (reusable != null && changes == null && broadcastPackages.isNullOrEmpty()) return@withContext reusable

        // Take the sequence before querying installed packages so concurrent changes remain visible to the next refresh.
        val apps = if (reusable != null) {
            val changedPackages = broadcastPackages.orEmpty().toMutableSet()
            changes?.packageNames?.let(changedPackages::addAll)
            val byPackage = reusable.ordered(AppSortOrder.PACKAGE).associateByTo(LinkedHashMap(), App::packageName)
            changedPackages.removeAll(excludedPackages)
            for (packageName in changedPackages) {
                val updated = packageManager.getPackageInfoOrNull(packageName)?.let { createApp(it, localeTags) }
                if (updated == null) byPackage.remove(packageName) else byPackage[packageName] = updated
            }
            byPackage.values.toList()
        } else {
            scan(ScanMode.ALL, localeTags)
        }
        withContext(Dispatchers.Default) {
            AppCatalog(changes?.sequenceNumber ?: sequence, generation, localeTags, apps, locales[0] ?: Locale.getDefault())
        }
    }

    private fun scan(scanMode: ScanMode, localeTags: String): List<App> =
        packageManager.getInstalledPackages(0).asSequence()
            .filter { it.packageName !in excludedPackages && scanMode.includes(it) }
            .mapNotNull { createApp(it, localeTags) }
            .toList()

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
            firstInstallTime = info.firstInstallTime,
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

    private companion object {
        const val PACKAGE_CHANGE_HISTORY = 64
    }
}
