package io.github.lecheeel.guise

import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.util.app.App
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
        instrumentation.runOnMainSync { store.refresh() }
        val original = withTimeout(10_000) { checkNotNull(store.appState.first { !it.isLoading }.catalog) }

        instrumentation.runOnMainSync {
            AppsStore.invalidateCatalog()
            assertSame(original, store.appState.value.catalog)
            store.refresh()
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
        val packageName = InstrumentationRegistry.getArguments().getString("appCatalogPackage")
        assumeTrue(packageName != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val store = GlobalContext.get().get<AppsStore>()
        instrumentation.runOnMainSync { store.refresh() }
        val initial = withTimeout(10_000) { checkNotNull(store.appState.first { !it.isLoading }.catalog) }
        assertTrue(initial.ordered(AppSortOrder.PACKAGE).none { it.packageName == packageName })
        instrumentation.sendStatus(2, Bundle().apply { putString("apps.package_fixture", "ready_to_install") })

        suspend fun awaitPackage(present: Boolean) = withTimeout(10_000) {
            store.appState.first { state ->
                state.catalog?.ordered(AppSortOrder.PACKAGE)?.any { it.packageName == packageName } == present
            }
        }

        val installed = checkNotNull(awaitPackage(present = true).catalog)
        assertNotSame(initial, installed)
        assertTrue(installed.ordered(AppSortOrder.INSTALL_TIME).any { it.packageName == packageName })
        instrumentation.sendStatus(2, Bundle().apply { putString("apps.package_fixture", "ready_to_remove") })

        val removed = checkNotNull(awaitPackage(present = false).catalog)
        assertNotSame(installed, removed)
        assertTrue(removed.ordered(AppSortOrder.UPDATE_TIME).none { it.packageName == packageName })
    }
}
