package io.github.lecheeel.guise

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.FrameworkActivityLog
import io.github.lecheeel.guise.client.FrameworkEventKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class FrameworkActivityLogTest {
    @Test
    fun activityIsBoundedAndRestoredByANewReader() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test.framework.activity.${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val log = FrameworkActivityLog { prefs }
            for (index in 1..80) log.record(FrameworkEventKind.SCOPE_RESULT, count = index, remaining = index % 2)
            val events = withTimeout(5_000) { log.events.first { it.firstOrNull()?.count == 80 } }
            assertEquals((80 downTo 17).toList(), events.map { it.count })
            assertFalse(events.first().isProblem)
            assertTrue(events[1].isProblem)
            assertEquals(events, FrameworkActivityLog { prefs }.snapshot())
        } finally {
            prefs.edit().clear().commit()
            context.deleteSharedPreferences(name)
        }
    }
}
