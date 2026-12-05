package io.github.lecheeel.guise.client

import io.github.libxposed.service.HookedTarget
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.OutputStream

@Serializable
internal data class FrameworkWork(
    val sync: ProfileSyncPhase = ProfileSyncPhase.DISCONNECTED,
    val scopePackages: List<String> = emptyList(),
    val submittedScopePackages: List<String> = emptyList(),
    val deviceScope: Boolean = false,
    val reloadPackages: List<String> = emptyList(),
    val deviceScopePackages: List<String> = emptyList(),
    val submittedDeviceScopePackages: List<String> = emptyList(),
    val deferredDeviceScopePackages: List<String> = emptyList(),
    val unapprovedScopePackages: List<String> = emptyList(),
    val scopeRequestsInFlight: List<String> = emptyList(),
)

@Serializable
private data class FrameworkReport(
    val schemaVersion: Int = 1,
    val appVersion: String,
    val androidApi: Int,
    val capturedAtMillis: Long,
    val sync: ProfileSyncPhase,
    val applicationsAwaitingScope: Int,
    val deviceScopePending: Boolean,
    val applicationsAwaitingReload: Int,
    val framework: FrameworkOverview?,
    val activity: List<FrameworkReportEvent>,
)

@Serializable
private data class FrameworkReportEvent(
    val timeMillis: Long,
    val kind: FrameworkEventKind,
    val count: Int,
    val remaining: Int,
)

@Serializable
private data class FrameworkOverview(
    val name: String,
    val version: String,
    val apiVersion: Int,
    val approvedScopeCount: Int,
    val processCounts: Map<String, Int>,
)

private val reportJson = Json {
    encodeDefaults = true
    prettyPrint = true
}

internal fun writeFrameworkReport(
    output: OutputStream,
    appVersion: String,
    androidApi: Int,
    capturedAtMillis: Long,
    diagnostics: FrameworkDiagnostics?,
    work: FrameworkWork,
    activity: List<FrameworkEvent>,
) {
    val report = FrameworkReport(
        appVersion = appVersion,
        androidApi = androidApi,
        capturedAtMillis = capturedAtMillis,
        sync = work.sync,
        applicationsAwaitingScope = work.scopePackages.size,
        deviceScopePending = work.deviceScope,
        applicationsAwaitingReload = work.reloadPackages.size,
        framework = diagnostics?.let {
            val counts = it.runningTargets.groupingBy { target -> target.state }.eachCount()
            FrameworkOverview(
                it.name, it.version, it.apiVersion, it.approvedPackages.size,
                HookedTarget.State.entries.associate { state -> state.name to (counts[state] ?: 0) },
            )
        },
        activity = activity.map { FrameworkReportEvent(it.timeMillis, it.kind, it.count, it.remaining) },
    )
    output.write(reportJson.encodeToString(report).toByteArray(Charsets.UTF_8))
}
