package io.github.lecheeel.guise

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.navigation.NavHostController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppOverridesDestination
import io.github.lecheeel.guise.ui.AppProfileDestination
import io.github.lecheeel.guise.ui.AppScopeDestination
import io.github.lecheeel.guise.ui.GuiseApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class AppProfileClipboardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun clipboardProfileIsValidatedIntoTheDraftAndDiscardLeavesSavedConfigurationUntouched() {
        val koin = GlobalContext.get()
        val store = koin.get<ModuleStore.Hooker>()
        val apps = koin.get<AppsStore>()
        val before = store.configuration.value
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            GuiseApp(navController = nav)
        }

        compose.runOnIdle { nav.navigate(AppOverridesDestination) }
        compose.onNodeWithText(label(R.string.settings_system_apps)).performClick().assertIsSelected()
        val appList = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
        val search = compose.onNodeWithText(label(R.string.settings_search_apps))
        search.performTextInput("com.android.settings")
        val target = hasText("com.android.settings") and hasClickAction() and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        compose.waitUntil(5_000) {
            val state = apps.appState.value
            state.catalog != null && !state.isLoading
        }
        appList.performScrollToNode(target)
        compose.onNode(target).performClick()

        val actionsLabel = label(R.string.settings_app_actions)
        val actions = compose.onNodeWithContentDescription(actionsLabel)
        compose.waitUntil(5_000) { runCatching { actions.assertIsDisplayed() }.isSuccess }
        val clipboard = checkNotNull(compose.activity.getSystemService(ClipboardManager::class.java))
        val imported = HookProfiles(
            properties = PropertiesProfile(brand = "Clipboard Import", model = "Clipboard Model"),
        )
        clipboard.setPrimaryClip(ClipData.newPlainText("Guise profile", imported.toJsonStr()))

        actions.performClick()
        compose.onAllNodes(isRoot()).printToLog("Clipboard menu roots")
        val importItem = compose.onNodeWithText(label(R.string.import_from_clipboard))
        compose.waitUntil(3_000) { runCatching { importItem.assertIsDisplayed() }.isSuccess }
        importItem.performClick()
        compose.onNodeWithText(label(R.string.profile_search_fields)).performTextInput("model")
        compose.onNodeWithText("Clipboard Model").assertIsDisplayed()
        compose.onNodeWithText(label(R.string.settings_save)).assertIsEnabled()
        assertEquals(before, store.configuration.value)

        clipboard.setPrimaryClip(ClipData.newPlainText("Guise profile", "not valid JSON"))
        actions.performClick()
        compose.waitUntil(3_000) { runCatching { importItem.assertIsDisplayed() }.isSuccess }
        importItem.performClick()
        compose.onNodeWithText("Clipboard Model").assertIsDisplayed()
        assertEquals(before, store.configuration.value)

        actions.performClick()
        val copyItem = compose.onNodeWithText(label(R.string.copy_to_clipboard))
        compose.waitUntil(3_000) { runCatching { copyItem.assertIsDisplayed() }.isSuccess }
        copyItem.performClick()
        val copied = HookProfiles.fromJsonStr(
            checkNotNull(clipboard.primaryClip).getItemAt(0).coerceToText(compose.activity).toString(),
        )
        assertEquals("Clipboard Import", copied.properties.brand)
        assertEquals("Clipboard Model", copied.properties.model)
        assertEquals(before, store.configuration.value)
        clipboard.clearPrimaryClip()

        compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()
        compose.onNodeWithText(label(R.string.draft_discard)).performClick()
        assertEquals(before, store.configuration.value)
    }

    @Test
    fun savedProfileStatusUpdatesWhenScopeChangesWhileTheEditorIsOpen() {
        assumeFalse(ModuleStatus.isModuleActive)
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val before = store.configuration.value
        val packageName = "com.android.settings"
        lateinit var nav: NavHostController
        try {
            store.updateConfiguration {
                before.copy(scope = AppScope(allowlist = setOf(packageName)),
                    overrides = before.overrides + (packageName to HookProfiles(fontScale = 1.3f)))
            }
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(AppProfileDestination(packageName)) }
            val offline = compose.onNodeWithText(label(R.string.profile_waiting_for_framework))
            compose.waitUntil(5_000) { runCatching { offline.assertIsDisplayed() }.isSuccess }
            compose.onNodeWithText(label(R.string.app_profile_apply_status)).assertIsDisplayed()
            store.setAppScope(AppScope(allowlist = emptySet()))
            val excluded = compose.onNodeWithText(label(R.string.scope_excluded))
            compose.waitUntil(5_000) { runCatching { excluded.assertIsDisplayed() }.isSuccess }
            compose.onNode(hasText(label(R.string.settings_scope)) and hasClickAction()).performClick()
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<AppScopeDestination>() == true) }
            assertEquals(1.3f, store.configuration.value.overrideFor(packageName).fontScale)
        } finally {
            store.updateConfiguration { before }
        }
    }

    private fun label(id: Int) = compose.activity.getString(id)
}
