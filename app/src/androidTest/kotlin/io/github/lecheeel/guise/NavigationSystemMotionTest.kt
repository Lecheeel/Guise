package io.github.lecheeel.guise

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.ui.LocalNavigationMotion
import io.github.lecheeel.guise.ui.NavigationMotion
import io.github.lecheeel.guise.ui.theme.AppTheme
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class NavigationSystemMotionTest {
    @Test
    fun navigationMotionFollowsTheSystemAnimatorScale() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val scale = Settings.Global.getFloat(target.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        val expected = when {
            scale == 0f -> NavigationMotion.NONE
            AppearancePreferences(target).appearance.value.reduceNavigationMotion -> NavigationMotion.REDUCED
            else -> NavigationMotion.FULL
        }
        val observed = AtomicReference<NavigationMotion>()
        val ready = CountDownLatch(1)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    AppTheme {
                        val motion = LocalNavigationMotion.current
                        SideEffect {
                            observed.set(motion)
                            if (motion == expected) ready.countDown()
                        }
                    }
                }
            }
            val matched = ready.await(5, TimeUnit.SECONDS)
            assertTrue("Animator scale $scale expected $expected, observed ${observed.get()}", matched)
        }
    }
}
