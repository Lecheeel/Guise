package io.github.lecheeel.guise

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.navigation.compose.rememberNavController
import io.github.lecheeel.guise.data.repository.profile.ProfileBackup
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.ProfileBackupDestination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.File

class ProfileBackupTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun selectedSectionRestoresThroughTheEditorAndExportsTheResult() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val shared = HookProfiles(wifiSsid = "backup-validation-实验室")
        val expected = original.copy(profile = shared)
        val input = File.createTempFile("guise-import", ".json", compose.activity.cacheDir)
        val output = File.createTempFile("guise-export", ".json", compose.activity.cacheDir)
        input.outputStream().use { ProfileBackup.write(it, ModuleConfiguration(profile = shared)) }
        val picker = TestFilePicker(Uri.fromFile(input), Uri.fromFile(output))
        try {
            lateinit var navigate: () -> Unit
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    val controller = rememberNavController()
                    GuiseApp(navController = controller)
                    navigate = { controller.navigate(ProfileBackupDestination) }
                }
            }
            compose.runOnIdle { navigate() }
            compose.onNodeWithText(label(R.string.backup_open)).performClick()
            val preview = compose.onNodeWithText(label(R.string.backup_preview))
            compose.waitUntil(5_000) { runCatching { preview.assertIsDisplayed() }.isSuccess }
            assertEquals(original, store.configuration.value)
            for (res in listOf(R.string.settings_overrides, R.string.settings_scope, R.string.device_profile_title)) {
                compose.onNodeWithText(label(res)).performScrollTo().performClick()
            }
            compose.onNodeWithText(label(R.string.backup_apply)).performScrollTo().performClick()
            compose.waitUntil(5_000) { store.configuration.value == expected }
            compose.onNodeWithText(label(R.string.backup_export)).performScrollTo().performClick()
            compose.waitUntil(5_000) { output.length() > 0 }
            assertEquals(expected, output.inputStream().use(ProfileBackup::read))
        } finally {
            store.updateConfiguration { original }
            input.delete()
            output.delete()
        }
    }

    private fun label(resId: Int) = compose.activity.getString(resId)

    private class TestFilePicker(private val input: Uri, private val output: Uri) : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                val uri = if (contract is ActivityResultContracts.OpenDocument) this@TestFilePicker.input else output
                Handler(Looper.getMainLooper()).post {
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
                }
            }
        }
    }
}
