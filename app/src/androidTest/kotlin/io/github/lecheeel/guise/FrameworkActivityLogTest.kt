package io.github.lecheeel.guise

import android.content.Context
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.FrameworkActivityLog
import io.github.lecheeel.guise.client.FrameworkEventKind
import io.github.lecheeel.guise.client.FrameworkReloadDetail
import io.github.lecheeel.guise.client.FrameworkReloadOutcome
import io.github.lecheeel.guise.client.FrameworkWork
import io.github.lecheeel.guise.client.writeFrameworkReport
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationReport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID

class FrameworkActivityLogTest {
    @Test
    fun activityIsBoundedAndRestoredByANewReader() = withPreferences { prefs ->
        val log = FrameworkActivityLog { prefs }
        for (index in 1..80) log.record(FrameworkEventKind.SCOPE_RESULT, count = index, remaining = index % 2)
        val events = withTimeout(5_000) { log.events.first { it.firstOrNull()?.count == 80 } }
        assertEquals((80 downTo 17).toList(), events.map { it.count })
        assertFalse(events.first().isProblem)
        assertTrue(events[1].isProblem)
        assertEquals(events, FrameworkActivityLog { prefs }.snapshot())
    }

    @Test
    fun reloadDetailsFitBesideLegacyActivityAndStayOutOfReports() = withPreferences { prefs ->
        val legacy = """[{"timeMillis":1,"kind":"RELOAD_RESULT","count":1}]"""
        prefs.edit().putString(FrameworkActivityLog.KEY, legacy).commit()
        val log = FrameworkActivityLog { prefs }
        val failures = listOf(
            FrameworkReloadDetail("com.example.fixture:worker", 78001, FrameworkReloadOutcome.TIMED_OUT),
            FrameworkReloadDetail("com.example.fixture:remote", 78002, FrameworkReloadOutcome.REQUEST_FAILED),
        )
        val audited = FrameworkReloadDetail(
            "com.example.inspected", 78003, FrameworkReloadOutcome.SUCCEEDED, HookInstallationReport(6, 2, 1),
        )
        val successes = (1..13).map { FrameworkReloadDetail("com.example.fixture$it", it, FrameworkReloadOutcome.SUCCEEDED) }
        log.recordReloads(successes + failures + audited, appsAwaitingRetry = 0)
        val events = withTimeout(5_000) { log.events.first { it.size == 2 } }
        val latest = events.first()
        assertEquals(14, latest.count)
        assertEquals(0, latest.remaining)
        assertEquals(4, latest.omittedReloadDetails)
        assertEquals(failures + audited + successes.take(9), latest.reloadDetails)
        assertTrue(latest.isProblem)
        assertFalse(events.last().isProblem)
        assertTrue(events.last().reloadDetails.isEmpty())
        assertEquals(events, FrameworkActivityLog { prefs }.snapshot())

        val output = ByteArrayOutputStream()
        writeFrameworkReport(output, "test", 34, 1L, null, FrameworkWork(), events)
        val json = Json.parseToJsonElement(output.toString(Charsets.UTF_8.name())).jsonObject
        val keys = setOf("timeMillis", "kind", "count", "remaining")
        assertTrue(json.getValue("activity").jsonArray.all { it.jsonObject.keys == keys })
    }

    private fun withPreferences(block: suspend (SharedPreferences) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test.framework.activity.${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            block(prefs)
        } finally {
            prefs.edit().clear().commit()
            context.deleteSharedPreferences(name)
        }
    }
}
