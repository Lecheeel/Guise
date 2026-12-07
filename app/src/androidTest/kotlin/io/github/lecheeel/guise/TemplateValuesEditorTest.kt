package io.github.lecheeel.guise

import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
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
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.util.UUID

class TemplateValuesEditorTest {
    @get:Rule(order = 0) val startup = StartupAccessRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun editingSurvivesRecreationAndSavesOnlyToTheTemplate() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val initial = HookProfiles(densityDpi = 288, timezone = "Etc/UTC")
        val saved = runBlocking { templates.add("Template ${UUID.randomUUID().toString().take(8)}", ProfileTemplateKind.APP, initial).first() }
        try {
            openTemplate(saved.name, R.string.dashboard_shared_profile)
            val density = label(R.string.density_dpi)
            searchFor(density)
            val row = hasText(density) and !hasSetTextAction()
            fields.performScrollToNode(row)
            compose.onNode(row).performClick()
            compose.onNode(hasSetTextAction() and hasText("288")).performTextReplacement("344")
            val value = compose.onNode(hasSetTextAction() and hasText("344"))
            compose.waitUntil(5_000) { runCatching { value.assertIsDisplayed() }.isSuccess }
            value.performImeAction()
            fields.performScrollToNode(row and hasText("344"))
            compose.activityRule.scenario.recreate()
            fields.performScrollToNode(row and hasText("344"))
            assertEquals(saved, runBlocking { templates.list().single { it.id == saved.id } })

            val back = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { back.dispatchOnBackCancelled() }
            compose.onNodeWithText(label(R.string.draft_unsaved_title)).assertDoesNotExist()
            fields.performScrollToNode(row and hasText("344"))
            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.onBackPressed() }
            compose.onNodeWithText(label(R.string.draft_unsaved_title)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.draft_save_and_leave)).performClick()
            compose.onNodeWithText(label(R.string.template_import)).assertIsDisplayed()
            assertEquals(saved.copy(profile = initial.copy(densityDpi = 344)), runBlocking { templates.list().single { it.id == saved.id } })
            assertEquals(original, profiles.configuration.value)
        } finally {
            runBlocking { templates.remove(saved.id) }
        }
    }

    @Test
    fun acceptsArabicDecimalInputAndSavesACanonicalNumber() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val initial = HookProfiles(fontScale = 1.3f)
        val saved = runBlocking {
            templates.add("Font " + UUID.randomUUID().toString().take(8), ProfileTemplateKind.APP, initial).first()
        }
        try {
            openTemplate(saved.name, R.string.dashboard_shared_profile)
            val fontScale = label(R.string.font_scale)
            searchFor(fontScale)
            val row = hasText(fontScale) and !hasSetTextAction()
            fields.performScrollToNode(row)
            compose.onNode(row).performClick()
            compose.onNode(hasSetTextAction() and hasText("1.3")).performTextReplacement("١٫٢٥")
            val value = compose.onNode(hasSetTextAction() and hasText("١٫٢٥"))
            compose.waitUntil(5_000) { runCatching { value.assertIsDisplayed() }.isSuccess }
            value.performImeAction()
            fields.performScrollToNode(row and hasText("1.25"))
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            compose.onNodeWithText(label(R.string.settings_save)).assertIsNotEnabled()
            assertEquals(saved.copy(profile = initial.copy(fontScale = 1.25f)), runBlocking { templates.list().single { it.id == saved.id } })
            assertEquals(original, profiles.configuration.value)
        } finally {
            runBlocking { templates.remove(saved.id) }
        }
    }

    @Test
    fun savesFullVersionCodesAndRejectsOverflow() {
        val templates = GlobalContext.get().get<ProfileTemplateStore>()
        val initial = HookProfiles(versionCode = 101)
        val saved = runBlocking {
            templates.add("Version " + UUID.randomUUID().toString().take(8), ProfileTemplateKind.APP, initial).first()
        }
        try {
            openTemplate(saved.name, R.string.dashboard_shared_profile)
            val versionCode = label(R.string.version_code)
            searchFor(versionCode)
            val row = hasText(versionCode) and !hasSetTextAction()
            fields.performScrollToNode(row)
            compose.onNode(row).performClick()
            val overflow = "9223372036854775808"
            val confirm = compose.onNodeWithText(label(R.string.confirm))
            compose.onNode(hasSetTextAction() and hasText("101")).performTextReplacement(overflow)
            confirm.assertIsNotEnabled()

            val maximum = Long.MAX_VALUE.toString()
            compose.onNode(hasSetTextAction() and hasText(overflow)).performTextReplacement(maximum)
            confirm.performClick()
            fields.performScrollToNode(row and hasText(maximum))
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            compose.onNodeWithText(label(R.string.settings_save)).assertIsNotEnabled()
            assertEquals(
                saved.copy(profile = initial.copy(versionCode = Long.MAX_VALUE)),
                runBlocking { templates.list().single { it.id == saved.id } },
            )
        } finally {
            runBlocking { templates.remove(saved.id) }
        }
    }

    @Test
    fun emptyDeviceTemplateDraftCanBeDiscardedAndKeepsItsSavedValues() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val saved = runBlocking {
            templates.add("Device ${UUID.randomUUID().toString().take(8)}", ProfileTemplateKind.DEVICE, HookProfiles(wifiSsid = "Test network")).first()
        }
        try {
            openTemplate(saved.name, R.string.device_profile_title)
            val ssid = label(R.string.profile_wifi_ssid)
            searchFor(ssid)
            fields.performScrollToNode(hasText(ssid) and hasText("Test network"))
            val clear = compose.activity.getString(R.string.settings_reset_value, ssid)
            compose.onNodeWithContentDescription(clear).performClick()
            compose.onNodeWithText(label(R.string.settings_save)).assertIsNotEnabled()
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText(label(R.string.draft_unsaved_title)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.draft_save_and_leave)).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.draft_discard)).performClick()
            compose.onNodeWithText(label(R.string.template_import)).assertIsDisplayed()
            assertEquals(saved, runBlocking { templates.list().single { it.id == saved.id } })
            assertEquals(original, profiles.configuration.value)
        } finally {
            runBlocking { templates.remove(saved.id) }
        }
    }

    private fun openTemplate(name: String, destination: Int) {
        compose.onNodeWithText(label(destination)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.templates_title)).performScrollTo().performClick()
        val actions = compose.onNodeWithContentDescription(compose.activity.getString(R.string.template_actions, name))
        compose.waitUntil(5_000) { runCatching { actions.assertIsDisplayed() }.isSuccess }
        actions.performClick()
        compose.onNodeWithText(label(R.string.template_edit_values)).performClick()
        compose.onNode(hasText(label(R.string.settings_save)) and !isEnabled()).assertIsDisplayed()
    }

    private fun searchFor(term: String) {
        val search = compose.onNodeWithText(label(R.string.profile_search_fields))
        search.performScrollTo().performTextReplacement(term)
        search.performImeAction()
    }

    private val fields get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))

    private fun label(id: Int) = compose.activity.getString(id)
}
