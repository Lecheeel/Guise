package io.github.lecheeel.guise

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.DefaultProfileDestination
import io.github.lecheeel.guise.ui.GuiseApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class DeviceCatalogEditorTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun brandFilterAndModelSearchPreviewAnExactVariantBeforeSaving() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val initial = HookProfiles(
            properties = PropertiesProfile(brand = "Keep my brand", product = "Keep my product"),
            wifiSsid = "Keep my network",
        )
        val expected = initial.copy(properties = initial.properties.copy(model = "SM-S928B", device = "e3q"))
        lateinit var nav: NavHostController
        try {
            store.setDefaultProfile(initial)
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            compose.onNodeWithText(label(R.string.device_catalog_title)).performScrollTo().performClick()
            compose.onNodeWithText(label(R.string.device_catalog_all_brands)).performClick()
            compose.onNodeWithText(label(R.string.device_catalog_brand_search)).performTextInput("Samsun")
            awaitText("Samsung")
            compose.onNodeWithText("Samsung").performClick()
            awaitText(label(R.string.device_catalog_search))
            compose.onNodeWithText(label(R.string.device_catalog_search)).performTextInput("SM-S928B")
            val row = compose.activity.getString(R.string.device_catalog_line, "Samsung", "SM-S928B", "e3q")
            awaitText(row)
            compose.onNodeWithText(row).performClick()
            awaitText(label(R.string.template_preview_detail))
            compose.onNodeWithText(label(R.string.template_preview_detail)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.template_apply_draft)).performClick()
            assertEquals(initial, store.configuration.value.profile)
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            compose.waitUntil(5_000) { store.configuration.value.profile == expected }
            assertEquals(original.copy(profile = expected), store.configuration.value)
        } finally {
            store.updateConfiguration { original }
        }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun label(res: Int): String = compose.activity.getString(res)
}
