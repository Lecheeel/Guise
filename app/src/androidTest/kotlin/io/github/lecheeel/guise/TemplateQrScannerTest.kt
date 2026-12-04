package io.github.lecheeel.guise

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.ContextCompat
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.ui.DefaultProfileDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.ProfileTemplateScannerDestination
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class TemplateQrScannerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun scannerWithoutPermissionSupportsPredictiveReturnToTheLibrary() {
        assumeTrue(compose.activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA))
        assumeFalse(ContextCompat.checkSelfPermission(compose.activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            GuiseApp(navController = nav)
        }
        compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
        compose.onNodeWithText(label(R.string.templates_title)).performScrollTo().performClick()
        compose.onNode(hasText(label(R.string.template_import)) and isEnabled()).performClick()
        compose.onNodeWithText(label(R.string.template_qr_scan)).performClick()
        val allow = compose.onNodeWithText(label(R.string.template_qr_camera_allow)).assertIsDisplayed()
        val left = allow.fetchSemanticsNode().positionInRoot.x
        val dispatcher = compose.activity.onBackPressedDispatcher
        compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_LEFT)) }
        assertTrue(allow.fetchSemanticsNode().positionInRoot.x > left)
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<ProfileTemplateScannerDestination>() == true) }
        allow.assertIsDisplayed()
        compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
        compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.38f, BackEventCompat.EDGE_RIGHT)) }
        assertTrue(allow.fetchSemanticsNode().positionInRoot.x < left)
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<ProfileTemplatesDestination>() == true) }
        compose.onNodeWithText(label(R.string.template_import)).assertIsDisplayed()
        allow.assertDoesNotExist()
    }

    private fun label(id: Int) = compose.activity.getString(id)
}
