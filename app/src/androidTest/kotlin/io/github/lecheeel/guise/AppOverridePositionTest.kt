package io.github.lecheeel.guise

import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import io.github.lecheeel.guise.data.AppListScreen
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.util.app.AppSortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class AppOverridePositionTest {
    @get:Rule(order = 0) val startup = StartupAccessRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    private val apps = GlobalContext.get().get<AppsStore>()
    private val store = GlobalContext.get().get<ModuleStore.Hooker>()
    private val appList get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.IndexForKey))

    @Test
    fun savedOverrideKeepsItsRowPositionUntilRefreshEvenAfterRecreation() {
        val target = "com.android.settings"
        withOverrides(emptyMap()) {
            openOverrides()
            val systemApps = compose.onNodeWithText(label(R.string.settings_system_apps))
            systemApps.performClick().assertIsSelected()
            setAppSearch("com.android")
            awaitApp(target)
            val originalIndex = rowIndex(target)
            assertTrue(originalIndex > 1)
            val row = hasText(target) and hasClickAction()
            appList.performScrollToNode(row)
            val originalOffset = rowOffsetInList(row)
            compose.onNode(row).performClick()
            saveDpi(320)
            compose.waitUntil(5_000) { store.configuration.value.overrides[target]?.densityDpi == 320 }

            compose.activityRule.scenario.recreate()
            val back = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_RIGHT)) }
            compose.onNodeWithText("com.android").assertIsDisplayed()
            compose.runOnIdle { back.onBackPressed() }
            awaitApp(target)
            assertEquals(originalIndex, rowIndex(target))
            assertEquals(originalOffset, rowOffsetInList(row), 2f)
            compose.onNode(row and hasText(label(R.string.override_is_set))).assertIsDisplayed()

            compose.onNodeWithContentDescription(label(R.string.apps_refresh)).performClick()
            compose.waitUntil(8_000) { !apps.appState.value.isLoading && rowIndex(target) == 1 }
            appList.performScrollToNode(hasText(label(R.string.settings_system_apps)))
            systemApps.assertIsSelected()
        }
    }

    @Test
    fun clearingAnOverrideRemovesOnlyThatRowFromTheConfiguredFilter() {
        val target = "com.android.settings"
        val profile = HookProfiles(densityDpi = 320)
        withOverrides(setOf(target, "com.android.systemui", "com.android.documentsui", "com.google.android.documentsui")
            .associateWith { profile }
        ) {
            openOverrides()
            setAppSearch("com.android")
            compose.onNodeWithText(label(R.string.overrides_only)).performClick().assertIsSelected()
            awaitApp(target)
            val neighbour = "com.android.systemui"
            val initialIndex = rowIndex(neighbour)
            assertTrue(initialIndex >= 1)
            val expectedIndex = initialIndex - if (rowIndex(target) < initialIndex) 1 else 0
            val row = hasText(target) and hasClickAction()
            appList.performScrollToNode(row)
            compose.onNode(row).performClick()
            val clear = compose.onNodeWithContentDescription(label(R.string.settings_reset_all))
            compose.waitUntil(5_000) { runCatching { clear.assertIsDisplayed() }.isSuccess }
            clear.performClick()
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            compose.waitUntil(5_000) { target !in store.configuration.value.overrides }
            compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()

            awaitApp(neighbour)
            assertEquals(-1, rowIndex(target))
            assertEquals(expectedIndex, rowIndex(neighbour))
            compose.onNodeWithText("com.android").assertIsDisplayed()
            appList.performScrollToNode(hasText(label(R.string.overrides_only)))
            compose.onNodeWithText(label(R.string.overrides_only)).assertIsSelected()
        }
    }

    private fun withOverrides(overrides: Map<String, HookProfiles>, body: () -> Unit) {
        val original = store.configuration.value
        val originalSort = apps.sortOrder(AppListScreen.OVERRIDES).value
        try {
            compose.runOnIdle { apps.setSortOrder(AppListScreen.OVERRIDES, AppSortOrder.NAME) }
            store.updateConfiguration { it.copy(overrides = overrides, scope = AppScope(allowlist = overrides.keys + "com.android.settings")) }
            body()
        } finally {
            store.updateConfiguration { original }
            compose.runOnIdle { apps.setSortOrder(AppListScreen.OVERRIDES, originalSort) }
        }
    }

    private fun openOverrides() {
        compose.onNode(hasText(label(R.string.settings_overrides)) and hasClickAction()).performScrollTo().performClick()
    }

    private fun setAppSearch(query: String) {
        val search = compose.onNodeWithText(label(R.string.settings_search_apps))
        search.performTextReplacement(query)
        search.performImeAction()
    }

    private fun saveDpi(density: Int) {
        val search = compose.onNodeWithText(label(R.string.profile_search_fields))
        compose.waitUntil(5_000) { runCatching { search.assertIsDisplayed() }.isSuccess }
        search.performTextReplacement(label(R.string.density_dpi))
        search.performImeAction()
        compose.onNode(hasText(label(R.string.density_dpi)) and hasClickAction() and !hasSetTextAction())
            .performClick()
        compose.onNode(hasSetTextAction() and !hasText(label(R.string.profile_search_fields), substring = true))
            .performTextReplacement(density.toString())
        compose.onNodeWithText(label(R.string.confirm)).performClick()
        compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
    }

    private fun awaitApp(packageName: String) {
        compose.waitUntil(8_000) { runCatching { rowIndex(packageName) >= 1 }.getOrDefault(false) }
    }

    private fun rowIndex(packageName: String) =
        appList.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](packageName)

    private fun rowOffsetInList(row: SemanticsMatcher) =
        compose.onNode(row).fetchSemanticsNode().positionInRoot.y - appList.fetchSemanticsNode().positionInRoot.y

    private fun label(id: Int) = compose.activity.getString(id)
}
