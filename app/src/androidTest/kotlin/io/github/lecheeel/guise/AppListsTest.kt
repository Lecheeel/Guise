package io.github.lecheeel.guise

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.data.AppListScreen
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppOverridesDestination
import io.github.lecheeel.guise.ui.AppProfileDestination
import io.github.lecheeel.guise.ui.AppScopeDestination
import io.github.lecheeel.guise.ui.DashboardDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.util.app.AppSortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class AppListsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun predictiveBackRestoresTheFilteredListAtTheSameApp() {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            GuiseApp(navController = nav)
        }
        compose.runOnIdle { nav.navigate(AppOverridesDestination) }
        val system = compose.onNodeWithText(label(R.string.settings_system_apps))
        system.performClick().assertIsSelected()
        val search = compose.onNodeWithText(label(R.string.settings_search_apps))
        search.performTextInput("com.android")
        search.performImeAction()

        val packageName = "com.android.settings"
        val target = hasText(packageName) and hasClickAction()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(target)
        val app = compose.onNode(target).assertIsDisplayed()
        val originalTop = app.fetchSemanticsNode().positionInRoot.y
        app.performClick()

        val save = compose.onNodeWithText(label(R.string.settings_save))
        compose.waitUntil(5_000) { runCatching { save.assertIsDisplayed() }.isSuccess }
        val editorX = save.fetchSemanticsNode().positionInRoot.x
        val dispatcher = compose.activity.onBackPressedDispatcher
        compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.24f, BackEventCompat.EDGE_LEFT)) }
        compose.onNodeWithText("com.android", substring = false).assertIsDisplayed()
        assertTrue(save.fetchSemanticsNode().positionInRoot.x > editorX)
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<AppProfileDestination>() == true) }
        save.assertIsDisplayed()

        compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.24f, BackEventCompat.EDGE_RIGHT)) }
        assertTrue(save.fetchSemanticsNode().positionInRoot.x < editorX)
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<AppOverridesDestination>() == true) }
        search.assertIsDisplayed()
        compose.onNodeWithText("com.android", substring = false).assertIsDisplayed()
        assertEquals(originalTop, app.fetchSemanticsNode().positionInRoot.y, 2f)
    }

    @Test
    fun appListsKeepIndependentOrdersAndScopeChangesStayInTheDraft() {
        val koin = GlobalContext.get()
        val apps = koin.get<AppsStore>()
        val originalScope = apps.sortOrder(AppListScreen.SCOPE).value
        val originalOverrides = apps.sortOrder(AppListScreen.OVERRIDES).value
        val store = koin.get<ModuleStore.Hooker>()
        val config = store.configuration.value
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            GuiseApp(navController = nav)
        }
        try {
            compose.runOnIdle {
                apps.setSortOrder(AppListScreen.SCOPE, AppSortOrder.NAME)
                apps.setSortOrder(AppListScreen.OVERRIDES, AppSortOrder.NAME)
                nav.navigate(AppOverridesDestination)
            }
            chooseOrder(R.string.apps_sort_name, R.string.apps_sort_update_time)
            compose.onNodeWithText(orderLabel(R.string.apps_sort_update_time)).assertIsDisplayed()
            compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()

            compose.runOnIdle { nav.navigate(AppScopeDestination) }
            val scopeList = compose.onNode(hasScrollAction())
            scopeList.performScrollToNode(hasText(orderLabel(R.string.apps_sort_name)))
            chooseOrder(R.string.apps_sort_name, R.string.apps_sort_package)
            val allowlist = config.scope.mode == ScopeMode.ALLOWLIST
            val count = if (allowlist) config.allowedPackages.size else config.scope.blocklist.size
            val summary = compose.activity.getString(if (allowlist) R.string.scope_allow_summary else R.string.scope_block_summary, count)
            scopeList.performScrollToNode(hasText(summary))
            val rules = compose.onNodeWithText(summary)
            rules.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label(R.string.scope_rules_collapsed)))
            rules.performClick()
            rules.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label(R.string.scope_rules_expanded)))
            val currentMode = label(if (allowlist) R.string.scope_allow else R.string.scope_block)
            scopeList.performScrollToNode(hasText(currentMode))
            compose.onNodeWithText(currentMode).assertIsSelected()
            scopeList.performScrollToNode(hasText(summary))
            rules.performClick()
            scopeList.performScrollToNode(hasText(label(R.string.settings_system_apps)))
            compose.onNodeWithText(label(R.string.settings_system_apps)).performClick()
            compose.onNodeWithText(label(R.string.settings_search_apps)).performTextInput("com.android.settings")
            val packageText = hasText("com.android.settings")
            scopeList.performScrollToNode(packageText)
            compose.onNode(isToggleable() and packageText).performClick()
            assertEquals(config, store.configuration.value)
            compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()
            compose.onNodeWithText(label(R.string.draft_discard)).performClick()
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DashboardDestination>() == true) }
            assertEquals(config, store.configuration.value)

            compose.runOnIdle { nav.navigate(AppOverridesDestination) }
            compose.onNodeWithText(orderLabel(R.string.apps_sort_update_time)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.settings_search_apps)).performTextReplacement("test query")
            val clearSearch = compose.onNodeWithContentDescription(label(R.string.apps_clear_search))
            compose.waitUntil(5_000) { runCatching { clearSearch.assertIsDisplayed() }.isSuccess }
            compose.onNodeWithText("test query").assertIsDisplayed()
            clearSearch.performClick()
            compose.onNodeWithText("test query").assertDoesNotExist()
            assertEquals(AppSortOrder.PACKAGE, apps.sortOrder(AppListScreen.SCOPE).value)
        } finally {
            compose.runOnIdle {
                apps.setSortOrder(AppListScreen.SCOPE, originalScope)
                apps.setSortOrder(AppListScreen.OVERRIDES, originalOverrides)
            }
        }
    }

    private fun chooseOrder(from: Int, to: Int) {
        compose.onNodeWithText(orderLabel(from)).performClick()
        compose.onNodeWithText(label(to)).performClick()
    }

    private fun orderLabel(order: Int): String = compose.activity.getString(R.string.apps_sort_by, label(order))
    private fun label(id: Int): String = compose.activity.getString(id)
}
