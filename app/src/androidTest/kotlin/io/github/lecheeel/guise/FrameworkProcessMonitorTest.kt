package io.github.lecheeel.guise

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.hook.ModuleStatus
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.core.context.GlobalContext

class FrameworkProcessMonitorTest {
    @Test
    fun reportsApprovedProcessStartAndExitWithoutManualRefresh() = runBlocking {
        val target = InstrumentationRegistry.getArguments().getString("diagnosticsTarget")
        assumeTrue("Requires a host-controlled process in the approved scope", !target.isNullOrBlank())
        val packageName = requireNotNull(target)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val service = withTimeout(12_000) { ModuleStatus.serviceState.filterNotNull().first() }
        val reader = GlobalContext.get().get<FrameworkDiagnosticsReader>()
        val observed = withTimeout(25_000) {
            reader.observeFramework(service, emptyFlow())
                .mapNotNull { if (it.refreshFailed) null else it.diagnostics }
                .map { diagnostics ->
                    check(packageName in diagnostics.approvedPackages) { "Approve the probe before starting this test" }
                    diagnostics.runningTargets.singleOrNull { it.processName == packageName }?.pid
                }
                .distinctUntilChanged()
                .onEach { pid ->
                    instrumentation.sendStatus(2, Bundle().apply {
                        putString("diagnosticsTargetState", if (pid == null) "absent" else "running")
                        if (pid != null) putInt("diagnosticsTargetPid", pid)
                    })
                }
                .take(3)
                .toList()
        }
        assertNull(observed.first())
        assertNotNull(observed[1])
        assertNull(observed.last())
    }
}
