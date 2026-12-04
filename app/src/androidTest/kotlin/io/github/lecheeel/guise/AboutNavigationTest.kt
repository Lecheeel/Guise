package io.github.lecheeel.guise

import android.app.LocaleConfig
import android.content.IntentFilter
import android.os.PatternMatcher
import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.ui.AboutDestination
import io.github.lecheeel.guise.ui.AttributionDestination
import io.github.lecheeel.guise.ui.AttributionsDestination
import io.github.lecheeel.guise.ui.EnvironmentDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.SettingsDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AboutNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var nav: NavHostController
    private val urls = mutableListOf<String>()

    @Before
    fun setup() {
        compose.setContent {
            nav = rememberNavController()
            val recordingHandler = object : UriHandler {
                override fun openUri(uri: String) {
                    urls += uri
                }
            }
            CompositionLocalProvider(LocalUriHandler provides recordingHandler) {
                GuiseApp(navController = nav)
            }
        }
    }

    @Test
    fun attributionDetailPreviewsItsParentAndReturnsToTheOriginalTab() {
        compose.runOnIdle { nav.navigate(EnvironmentDestination) }
        openAbout()
        compose.onNodeWithText(label(R.string.attributions_title)).performScrollTo().performClick()
        compose.onNodeWithText("mcc-mnc-list").performClick()
        val upstream = compose.onNodeWithText(label(R.string.attribution_upstream))
        val before = upstream.fetchSemanticsNode().positionInRoot.x
        val dispatcher = compose.activity.onBackPressedDispatcher
        val edge = BackEventCompat.EDGE_RIGHT
        compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, edge)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.42f, edge)) }
        assertTrue(upstream.fetchSemanticsNode().positionInRoot.x < before)
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<AttributionDestination>() == true) }
        upstream.assertIsDisplayed()

        compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, edge)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.68f, edge)) }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<AttributionsDestination>() == true) }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<AboutDestination>() == true) }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<SettingsDestination>() == true) }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<EnvironmentDestination>() == true) }
    }

    @SdkSuppress(minSdkVersion = 33)
    @Test
    fun appLanguageOpensAndroidSettingsForTheInstalledPackage() {
        val localeConfig = LocaleConfig(compose.activity)
        assertEquals(LocaleConfig.STATUS_SUCCESS, localeConfig.status)
        assertEquals(setOf("en", "zh-CN", "ja", "ar"), localeConfig.supportedLocales?.toLanguageTags()?.split(',')?.toSet())

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val filter = IntentFilter(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
            addDataScheme("package")
            addDataSchemeSpecificPart(compose.activity.packageName, PatternMatcher.PATTERN_LITERAL)
        }
        val monitor = instrumentation.addMonitor(filter, null, true)
        try {
            compose.onNodeWithContentDescription(label(R.string.app_settings_title)).performClick()
            compose.onNodeWithText(label(R.string.app_language_title)).performScrollTo().performClick()
            assertEquals(1, monitor.hits)
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<SettingsDestination>() == true) }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun aboutLinksToTheCorrectProjectsAndRendersBundledLicenses() {
        openAbout()
        val version = compose.activity.getString(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        compose.onNodeWithText(version).assertIsDisplayed()
        openLink(R.string.about_source_code)
        openLink(R.string.about_report_issue)
        openLink(R.string.about_original_project)

        compose.onNodeWithText(label(R.string.attributions_title)).performScrollTo().performClick()
        compose.onNodeWithText("mcc-mnc-list").performClick()
        compose.onNodeWithText("Copyright (c) 2016 Peter Bakondy", substring = true).performScrollTo().assertIsDisplayed()
        openLink(R.string.attribution_upstream)
        compose.onNodeWithContentDescription(label(R.string.navigate_back)).performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("libxposed service"))
        compose.onNodeWithText("libxposed service").performClick()
        compose.onNodeWithText("TERMS AND CONDITIONS", substring = true).performScrollTo().assertIsDisplayed()
        openLink(R.string.attribution_upstream)
        assertEquals(
            listOf(
                "https://github.com/Lecheeel/Guise",
                "https://github.com/Lecheeel/Guise/issues",
                "https://github.com/Houvven/Guise",
                "https://github.com/pbakondy/mcc-mnc-list/tree/97bc165252bb9bb5b37946898ec556c29a38feb8",
                "https://github.com/libxposed/service",
            ),
            urls,
        )
    }

    private fun openAbout() {
        compose.onNodeWithContentDescription(label(R.string.app_settings_title)).performClick()
        compose.onNodeWithText(label(R.string.about_title)).performScrollTo().performClick()
    }

    private fun openLink(title: Int) {
        compose.onNodeWithText(label(title)).performScrollTo().performClick()
    }

    private fun label(id: Int) = compose.activity.getString(id)
}
