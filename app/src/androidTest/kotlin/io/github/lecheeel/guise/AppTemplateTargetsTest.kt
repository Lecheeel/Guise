package io.github.lecheeel.guise

import android.os.ParcelFileDescriptor.AutoCloseInputStream
import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.util.UUID

class AppTemplateTargetsTest {
    @get:Rule(order = 0) val startup = StartupAccessRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun reviewsAndAppliesTwoAppsWithoutChangingOtherSettingsOrScope() {
        val services = GlobalContext.get()
        val store = services.get<ModuleStore.Hooker>()
        val library = services.get<ProfileTemplateStore>()
        val original = store.configuration.value
        val first = "io.github.lecheeel.guiseprobe.a"
        val second = "io.github.lecheeel.guiseprobe.b"
        val title = "Batch fixture ${UUID.randomUUID()}"
        val firstProfile = HookProfiles(wifiSsid = "Existing override", fontScale = 1.1f)
        val shared = HookProfiles(timezone = "Etc/UTC", fontScale = 1.2f)
        val initial = original.copy(
            profile = shared,
            scope = AppScope(allowlist = setOf(first, second)),
            overrides = (original.overrides - second) + (first to firstProfile),
        )
        val template = runBlocking { library.add(title, ProfileTemplateKind.APP, HookProfiles(fontScale = 1.5f)).first() }
        try {
            store.updateConfiguration { initial }
            openTemplate(title)
            compose.onNodeWithText(label(R.string.template_choose_apps)).performClick()

            val names = listOf(first, second)
            for (name in names) {
                val row = hasText(name) and isToggleable()
                compose.waitUntil(8_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(row)
                compose.onNode(row).performClick().assertIsOn()
            }
            val review = plural(R.plurals.template_review_apps, 2)
            val apply = plural(R.plurals.template_apply_apps, 2)
            compose.onNodeWithText(review).performClick()
            compose.onNodeWithText(apply).assertIsDisplayed()
            for (oldScale in listOf("1.1", "1.2")) {
                val delta = compose.activity.getString(R.string.template_field_change, oldScale, "1.5")
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(delta))
                compose.onNodeWithText(delta).assertIsDisplayed()
            }
            assertEquals(initial, store.configuration.value)

            val dispatcher = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, .4f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
            compose.onNodeWithText(apply).assertIsDisplayed()

            compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()
            compose.onNodeWithText(review).assertIsDisplayed().performClick()
            compose.activityRule.scenario.recreate()
            compose.onNodeWithText(apply).assertIsDisplayed().performClick()

            val expected = initial.copy(overrides = initial.overrides + mapOf(
                first to firstProfile.copy(fontScale = 1.5f), second to shared.copy(fontScale = 1.5f),
            ))
            compose.waitUntil(8_000) { store.configuration.value == expected }
            val libraryTitle = compose.onNodeWithText(label(R.string.templates_title))
            compose.waitUntil(8_000) { libraryTitle.isDisplayed() }
            val pending = runBlocking { services.get<PendingScopeRequests>().snapshot() }
            assertTrue(pending.applications.containsAll(names))
        } finally {
            store.updateConfiguration { original }
            runBlocking {
                services.get<PendingScopeRequests>().onFrameworkAvailable()
                library.remove(template.id)
            }
        }
    }

    @Test
    fun selectionSurvivesPredictiveBackToPreviewButEndsWhenPreviewCloses() {
        val settings = "com.android.settings"
        val systemUi = "com.android.systemui"
        val selectedOnly = label(R.string.scope_selected_only)
        withSelectionTemplate(setOf(settings, systemUi)) { title ->
            chooseApps()
            compose.onNodeWithText(label(R.string.settings_system_apps)).performClick().assertIsSelected()
            selectApp(settings)
            selectApp(systemUi)
            val review = plural(R.plurals.template_review_apps, 2)

            previewBack(BackEventCompat.EDGE_LEFT, title, commit = false)
            compose.onNodeWithText(review).assertIsDisplayed()
            previewBack(BackEventCompat.EDGE_RIGHT, title, commit = true)
            compose.activityRule.scenario.recreate()
            chooseApps()
            assertTrue("Expected the retained selection for $review", compose.onNodeWithText(review).isDisplayed())

            compose.onNodeWithText(label(R.string.settings_system_apps)).performClick().assertIsSelected()
            val list = compose.onNode(hasScrollToIndexAction())
            assertTrue(list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]("com.android.shell") >= 0)
            compose.onNodeWithText(selectedOnly).performClick().assertIsSelected()
            compose.onNode(hasText(settings) and isToggleable()).assertIsOn()
            compose.onNode(hasText(systemUi) and isToggleable()).assertIsOn()
            assertEquals(-1, list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey]("com.android.shell"))
            compose.onNodeWithText(review).performClick()
            goBack()
            compose.onNodeWithText(selectedOnly).assertIsSelected()
            compose.onNode(hasText(settings) and isToggleable()).performClick()
            compose.onNodeWithText(plural(R.plurals.template_review_apps, 1)).assertIsDisplayed()

            goBack()
            goBack()
            compose.onNodeWithText(title).performClick()
            chooseApps()
            compose.onNodeWithText(plural(R.plurals.template_review_apps, 0)).assertIsNotEnabled()
        }
    }

    @Test
    fun anUninstalledSelectionCanBeRemovedFromTheDraft() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = "io.github.lecheeel.guise.catalogfixture"
        assumeTrue(InstrumentationRegistry.getArguments().getString("templateUninstallFixture") == packageName)
        withSelectionTemplate(setOf(packageName)) {
            chooseApps()
            selectApp(packageName)
            compose.onNodeWithText(label(R.string.scope_selected_only)).performClick().assertIsSelected()
            val result = instrumentation.uiAutomation.executeShellCommand("pm uninstall $packageName")
            AutoCloseInputStream(result).bufferedReader().use {
                assertEquals("Success", it.readText().trim())
            }

            val unavailable = hasText(packageName) and hasText(label(R.string.scope_app_uninstalled)) and isToggleable()
            val row = compose.onNode(unavailable)
            compose.waitUntil(8_000) { row.isDisplayed() }
            compose.onNodeWithText(plural(R.plurals.template_review_apps, 1)).assertIsNotEnabled()
            row.performClick()
            compose.onNodeWithText(plural(R.plurals.template_review_apps, 0)).assertIsNotEnabled()
            compose.onNodeWithText(label(R.string.settings_no_results)).assertIsDisplayed()
        }
    }

    private fun withSelectionTemplate(packages: Set<String>, test: (String) -> Unit) {
        val services = GlobalContext.get()
        val store = services.get<ModuleStore.Hooker>()
        val library = services.get<ProfileTemplateStore>()
        val original = store.configuration.value
        val initial = original.copy(scope = AppScope(allowlist = packages), environmentReplay = null)
        val title = "Selection fixture ${UUID.randomUUID()}"
        val template = runBlocking { library.add(title, ProfileTemplateKind.APP, HookProfiles(fontScale = 1.5f)).first() }
        try {
            store.updateConfiguration { initial }
            openTemplate(title)
            test(title)
            assertEquals(initial, store.configuration.value)
        } finally {
            store.updateConfiguration { original }
            runBlocking { library.remove(template.id) }
        }
    }

    private fun openTemplate(title: String) {
        compose.onNodeWithText(label(R.string.settings_overrides)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(label(R.string.templates_title)).performClick()
        compose.waitUntil(8_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText(title).performClick()
    }

    private fun chooseApps() {
        val choose = compose.onNodeWithText(label(R.string.template_choose_apps))
        compose.waitUntil(8_000) { choose.isDisplayed() }
        choose.performClick()
    }

    private fun goBack() = compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()

    private fun selectApp(packageName: String) {
        val search = compose.onNodeWithText(label(R.string.settings_search_apps))
        search.performTextReplacement(packageName)
        search.performImeAction()
        val list = compose.onNode(hasScrollToIndexAction())
        compose.waitUntil(8_000) {
            runCatching { list.fetchSemanticsNode().config[SemanticsProperties.IndexForKey](packageName) >= 0 }
                .getOrDefault(false)
        }
        val row = hasText(packageName) and isToggleable()
        list.performScrollToNode(row)
        compose.onNode(row).performClick().assertIsOn()
    }

    private fun previewBack(edge: Int, title: String, commit: Boolean) {
        val back = compose.activity.onBackPressedDispatcher
        compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, edge)) }
        compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.4f, edge)) }
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.runOnIdle { if (commit) back.onBackPressed() else back.dispatchOnBackCancelled() }
    }

    private fun label(id: Int) = compose.activity.getString(id)

    private fun plural(id: Int, count: Int) = compose.activity.resources.getQuantityString(id, count, count)
}
