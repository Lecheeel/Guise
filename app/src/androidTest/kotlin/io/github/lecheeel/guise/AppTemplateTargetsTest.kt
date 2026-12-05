package io.github.lecheeel.guise

import androidx.activity.BackEventCompat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.util.UUID

class AppTemplateTargetsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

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
            compose.onNodeWithText(label(R.string.settings_overrides)).performScrollTo().performClick()
            compose.onNodeWithContentDescription(label(R.string.templates_title)).performClick()
            compose.waitUntil(8_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().size == 1 }
            compose.onNodeWithText(title).performClick()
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

    private fun label(id: Int) = compose.activity.getString(id)

    private fun plural(id: Int, count: Int) = compose.activity.resources.getQuantityString(id, count, count)
}
