package io.github.lecheeel.guise

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.store.PendingAppReloads
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class AppProfileReloadRetryTest {
    @Test
    fun retryOfflineKeepsTheJournalAndTreatsAnUnqueuedAppAsSaved() {
        assumeFalse(ModuleStatus.isModuleActive)
        val target = "com.example.pending"
        withJournal(setOf(target)) { context, store ->
            assertEquals(ProfileApplyStatus.SAVED, FrameworkClient.retryAppReload(store, context.packageManager, "com.example.other"))
            assertEquals(ProfileApplyStatus.WAITING_FOR_FRAMEWORK, FrameworkClient.retryAppReload(store, context.packageManager, target))
            assertEquals(PendingAppReloads(12, setOf(target)), store.pendingAppReloads())
        }
    }

    @Test
    fun retryApprovedRunningTargetCompletesOnlyThatJournalEntry() {
        val target = InstrumentationRegistry.getArguments().getString("reloadTarget")
        assumeTrue(!target.isNullOrBlank())
        val packageName = checkNotNull(target)
        val other = "com.example.unrelated"
        withJournal(setOf(packageName, other)) { context, store ->
            val service = withTimeout(10_000) { FrameworkClient.synchronizedServiceState.filterNotNull().first() }
            assertTrue(packageName in service.scope)
            val uid = context.packageManager.getPackageUid(packageName, 0)
            fun pids() = service.runningTargets.filter { it.uid == uid && it.processName.substringBefore(':') == packageName }
                .mapTo(mutableSetOf()) { it.pid }
            val before = pids()
            assertTrue(before.isNotEmpty())
            assertEquals(ProfileApplyStatus.HOT_RELOADED, FrameworkClient.retryAppReload(store, context.packageManager, packageName))
            assertEquals(PendingAppReloads(12, setOf(other)), store.pendingAppReloads())
            assertEquals(before, pids())
        }
    }

    private fun withJournal(
        packages: Set<String>,
        block: suspend (Context, SharedPreferenceModuleStore.Hooker) -> Unit,
    ) = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = ".test.${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences(name + suffix, mode)
        }
        val framework = SharedPreferenceModuleStore.FRAMEWORK_STATE
        val prefs = context.getSharedPreferences(framework, Context.MODE_PRIVATE)
        check(prefs.edit().putLong("app_reload_generation", 12).putStringSet("app_reload_packages", packages).commit())
        try {
            block(context, SharedPreferenceModuleStore.Hooker(context))
        } finally {
            target.deleteSharedPreferences(framework + suffix)
            target.deleteSharedPreferences(SharedPreferenceModuleStore.NAME + suffix)
        }
        Unit
    }
}
