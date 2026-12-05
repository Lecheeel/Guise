package io.github.lecheeel.guise.hook.diagnostics

import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Test

class HookInstallationAuditTest {
    @Test
    fun recordsResultsOnlyOnTheInstallationThreadUntilTheAuditFinishes() {
        val audit = HookInstallationAudit()
        audit.interceptorRegistered()
        audit.interceptorRegistered()
        audit.staticFieldWritten()
        audit.warning()

        thread {
            audit.interceptorRegistered()
            audit.staticFieldWritten()
            audit.warning()
        }.join()

        val expected = HookInstallationReport(2, 1, 1)
        assertEquals(expected, audit.finish())
        audit.interceptorRegistered()
        audit.staticFieldWritten()
        audit.warning()
        assertEquals(expected, audit.finish())
    }
}
