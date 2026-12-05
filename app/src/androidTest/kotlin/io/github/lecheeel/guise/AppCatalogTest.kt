package io.github.lecheeel.guise

import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppCatalog
import io.github.lecheeel.guise.util.app.AppScanner
import io.github.lecheeel.guise.util.app.AppSortOrder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.core.context.GlobalContext

class AppCatalogTest {
    @Test
    fun foregroundInvalidationRefreshesTheCatalogOnDemand() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = GlobalContext.get().get<AppsStore>()
        instrumentation.runOnMainSync { store.refreshIfStale() }
        val original = withTimeout(10_000) { checkNotNull(store.appState.first { !it.isLoading }.catalog) }

        instrumentation.runOnMainSync {
            AppsStore.invalidateCatalog()
            assertSame(original, store.appState.value.catalog)
            store.refreshIfStale()
        }

        val updated = withTimeout(10_000) {
            checkNotNull(store.appState.first { it.catalog != null && it.catalog !== original }.catalog)
        }
        assertTrue(updated.ordered(AppSortOrder.PACKAGE).isNotEmpty())
    }

    @Test
    fun catalogSortsRealPackageTimestampsAndReusesAnUnchangedSnapshot() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val scanner = GlobalContext.get().get<AppScanner>()
        val catalog = scanner.refreshCatalog(null)
        val apps = catalog.ordered(AppSortOrder.NAME)
        val packages = instrumentation.targetContext.packageManager.getInstalledPackages(0).associateBy { it.packageName }
        assertTrue(apps.isNotEmpty())
        assertTrue(apps.zipWithNext().none { (first, second) -> first.isSystemApp && !second.isSystemApp })
        assertEquals(apps.map(App::packageName).sorted(), catalog.ordered(AppSortOrder.PACKAGE).map(App::packageName))
        apps.forEach { app ->
            val info = checkNotNull(packages[app.packageName])
            assertEquals(info.firstInstallTime, app.firstInstallTime)
            assertEquals(info.lastUpdateTime, app.lastUpdateTime)
        }
        val installedFirst = compareByDescending<App> { packages.getValue(it.packageName).firstInstallTime }.thenBy(App::packageName)
        val updatedFirst = compareByDescending<App> { packages.getValue(it.packageName).lastUpdateTime }.thenBy(App::packageName)
        assertEquals(apps.sortedWith(installedFirst), catalog.ordered(AppSortOrder.INSTALL_TIME))
        assertEquals(apps.sortedWith(updatedFirst), catalog.ordered(AppSortOrder.UPDATE_TIME))

        val full = LongArray(7)
        val cached = LongArray(7)
        for (index in full.indices) {
            val started = SystemClock.elapsedRealtimeNanos()
            val refreshed = scanner.refreshCatalog(null)
            val scanned = SystemClock.elapsedRealtimeNanos()
            val reused = scanner.refreshCatalog(refreshed)
            full[index] = scanned - started
            cached[index] = SystemClock.elapsedRealtimeNanos() - scanned
            assertSame(refreshed, reused)
        }
        instrumentation.sendStatus(2, Bundle().apply {
            putInt("apps.count", apps.size)
            putLong("apps.full_refresh_median_us", full.sorted()[full.size / 2] / 1_000)
            putLong("apps.cached_refresh_median_us", cached.sorted()[cached.size / 2] / 1_000)
        })
    }

    @Test
    fun catalogReflectsPackageInstallationAndRemoval() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val packageName = arguments.getString("appCatalogPackage")
        assumeTrue(packageName != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = GlobalContext.get().get<AppsStore>()
        val scanner = GlobalContext.get().get<AppScanner>()
        instrumentation.runOnMainSync { store.refresh() }
        val initial = withTimeout(10_000) { checkNotNull(store.appState.first { !it.isLoading }.catalog) }
        fun AppCatalog.app(name: String?) = ordered(AppSortOrder.PACKAGE).find { it.packageName == name }
        assertEquals(null, initial.app(packageName))
        val unchanged = checkNotNull(initial.app("com.android.settings"))
        instrumentation.sendStatus(2, Bundle().apply { putString("apps.package_fixture", "ready_to_install") })

        suspend fun awaitPackage(versionCode: Long?) = withTimeout(10_000) {
            checkNotNull(store.appState.first { it.catalog != null && it.catalog.app(packageName)?.versionCode == versionCode }.catalog)
        }

        val installed = awaitPackage(versionCode = 1)
        assertNotSame(initial, installed)
        assertSame(unchanged, installed.app(unchanged.packageName))
        assertTrue(installed.ordered(AppSortOrder.INSTALL_TIME).any { it.packageName == packageName })

        val full = LongArray(7)
        val incremental = LongArray(7)
        for (index in full.indices) {
            val started = SystemClock.elapsedRealtimeNanos()
            val rebuilt = scanner.refreshCatalog(null)
            val rebuiltAt = SystemClock.elapsedRealtimeNanos()
            val refreshed = scanner.refreshCatalog(initial)
            full[index] = rebuiltAt - started
            incremental[index] = SystemClock.elapsedRealtimeNanos() - rebuiltAt
            AppSortOrder.entries.forEach { order -> assertEquals(rebuilt.ordered(order), refreshed.ordered(order)) }
        }
        instrumentation.sendStatus(2, Bundle().apply {
            putLong("apps.fixture_full_refresh_median_us", full.sorted()[full.size / 2] / 1_000)
            putLong("apps.fixture_incremental_refresh_median_us", incremental.sorted()[incremental.size / 2] / 1_000)
        })

        val newLabel = arguments.getString("appCatalogReplacementLabel")
        if (newLabel != null) {
            instrumentation.sendStatus(2, Bundle().apply { putString("apps.package_fixture", "ready_to_replace") })
            val replaced = awaitPackage(versionCode = 2)
            assertSame(unchanged, replaced.app(unchanged.packageName))
            assertEquals(newLabel, replaced.app(packageName)?.name)
            assertEquals(installed.app(packageName)?.firstInstallTime, replaced.app(packageName)?.firstInstallTime)
        }
        instrumentation.sendStatus(2, Bundle().apply { putString("apps.package_fixture", "ready_to_remove") })

        val removed = awaitPackage(versionCode = null)
        assertNotSame(installed, removed)
        assertSame(unchanged, removed.app(unchanged.packageName))
        assertTrue(removed.ordered(AppSortOrder.UPDATE_TIME).none { it.packageName == packageName })
    }
}
