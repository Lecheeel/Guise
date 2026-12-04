package io.github.lecheeel.guise

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppProfileDestination
import io.github.lecheeel.guise.ui.DefaultProfileDestination
import io.github.lecheeel.guise.ui.GuiseApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.util.UUID

class ProfileTemplateTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun templateMovesFromSharedProfileToAppDraftAndPreservesOtherFields() {
        val services = GlobalContext.get()
        val profiles = services.get<ModuleStore.Hooker>()
        val templates = services.get<ProfileTemplateStore>()
        val original = profiles.configuration.value
        val packageName = "com.android.settings"
        val title = "Lab ${UUID.randomUUID().toString().take(8)}"
        val source = HookProfiles(wifiSsid = "Template Wi-Fi", simPresent = false)
        val target = HookProfiles(packageName = packageName, timezone = "Etc/UTC")
        val expected = target.copy(wifiSsid = source.wifiSsid, simPresent = false)
        lateinit var nav: NavHostController
        try {
            profiles.setDefaultProfile(source)
            profiles.set(target)
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            compose.onNode(hasText(label(R.string.template_save_current)) and isEnabled()).performClick()
            compose.onNodeWithText(label(R.string.template_name)).performTextInput(title)
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            awaitText(title)
            assertEquals(source, runBlocking { templates.list().single { it.name == title } }.profile)

            Espresso.pressBack()
            compose.runOnIdle { nav.navigate(AppProfileDestination(packageName)) }
            awaitText(label(R.string.templates_title))
            openTemplates()
            awaitText(title)
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithText(label(R.string.template_preview_detail)).assertIsDisplayed()
            compose.onNodeWithText("Template Wi-Fi", substring = true).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.template_apply_draft)).performClick()
            assertEquals(target, profiles.configuration.value.overrideFor(packageName))
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            compose.waitUntil(5_000) { profiles.configuration.value.overrideFor(packageName) == expected }
            assertEquals(source, profiles.configuration.value.profile)
            assertEquals(original.device, profiles.configuration.value.device)
        } finally {
            profiles.updateConfiguration { original }
            runBlocking {
                templates.list().filter { it.kind == ProfileTemplateKind.APP && it.name == title }.forEach { templates.remove(it.id) }
            }
        }
    }

    private fun openTemplates() = compose.onNodeWithText(label(R.string.templates_title)).performScrollTo().performClick()

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun label(res: Int): String = compose.activity.getString(res)
}
