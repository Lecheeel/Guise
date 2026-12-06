package io.github.lecheeel.guise.debug

import android.content.Context
import android.net.Uri
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.client.FrameworkProcess
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.client.deviceScopePackages
import io.github.lecheeel.guise.client.requiredDeviceScopes
import io.github.lecheeel.guise.client.toFrameworkProcess
import io.github.lecheeel.guise.data.camera.VirtualCameraSettings
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.environment.EnvironmentPlayback
import io.github.lecheeel.guise.data.repository.profile.AndroidIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.AdvertisingIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.IccidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImeiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImsiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MacAddressRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MeidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MobileNetworkTypeRepo
import io.github.lecheeel.guise.data.repository.profile.SerialNumberRandomRepo
import io.github.lecheeel.guise.data.repository.profile.NetworkType
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo_Enum
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.screen.profile.template.applyAppTemplate
import io.github.lecheeel.guise.ui.screen.profile.template.planAppTemplate
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppScanner
import io.github.libxposed.service.HookedTarget
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import org.koin.core.context.GlobalContext
import java.io.File

private val packageNamePattern = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)*")

@Serializable
internal data class DebugRequest(
    val method: String,
    val packageName: String? = null,
    val pid: Int? = null,
    val profile: HookProfiles? = null,
    val scope: AppScope? = null,
    val device: DeviceProfile? = null,
    val kind: String? = null,
    val query: String? = null,
    val offset: Int = 0,
    val limit: Int = 50,
    val recordId: String? = null,
    val mediaName: String? = null,
    val packageNames: Set<String> = emptySet(),
) {
    fun targetPackage(): String {
        require(packageName != null && packageNamePattern.matches(packageName)) { "A valid packageName is required" }
        return packageName
    }
}

internal object DebugApi {
    private val store: ModuleStore.Hooker get() = GlobalContext.get().get()
    private val apps: AppScanner get() = GlobalContext.get().get()
    private val packageManager get() = GlobalContext.get().get<Context>().packageManager

    fun execute(request: DebugRequest): JsonElement = when (request.method) {
        "status" -> status()
        "framework.diagnostics" -> ModuleStatus.service?.let { service ->
            val diagnostics = FrameworkClient.readDiagnostics(service)
            buildJsonObject {
                put("name", diagnostics.name)
                put("version", diagnostics.version)
                put("apiVersion", diagnostics.apiVersion)
                put("approvedPackages", buildJsonArray { diagnostics.approvedPackages.forEach { add(JsonPrimitive(it)) } })
                put("runningTargets", buildJsonArray { diagnostics.runningTargets.forEach { add(it.toJson()) } })
            }
        } ?: JsonNull
        "framework.work" -> runBlocking {
            val reader = GlobalContext.get().get<FrameworkDiagnosticsReader>()
            buildJsonObject {
                put("work", Json.encodeToJsonElement(reader.snapshot()))
                put("activity", Json.encodeToJsonElement(reader.activitySnapshot()))
            }
        }
        "apps.list" -> listApps(request)
        "apps.get" -> requireNotNull(apps.getAppAsUser(request.targetPackage())) { "Package is not in the app list" }.toJson()
        "profiles.list" -> request.page(store.configuredPackages.sorted(), ::JsonPrimitive)
        "profiles.get" -> readProfile(request.targetPackage())
        "profiles.put" -> {
            val profile = requireNotNull(request.profile) { "A profile object is required" }
            require(profile.isAvailable) { "Use profiles.clear to remove a profile" }
            saveProfile(request.targetPackage(), profile)
        }
        "profiles.clear" -> saveProfile(request.targetPackage(), HookProfiles.Empty)
        "profiles.retry" -> {
            val target = request.targetPackage()
            val status = runBlocking { FrameworkClient.retryAppReload(store, packageManager, target) }
            readProfile(target, status)
        }
        "profiles.apply-template" -> runBlocking {
            val template = requireNotNull(request.profile) { "A profile object is required" }
            val packages = request.packageNames
            require(packages.isNotEmpty() && packages.all { packageNamePattern.matches(it) && AppScope.supports(it) }) {
                "Eligible packageNames are required"
            }
            val current = store.configuration.value
            check(current.environmentReplay == null) { "Application profiles are locked during environment replay" }
            val installed = packages.filterTo(mutableSetOf()) { apps.getAppAsUser(it) != null }
            val plan = planAppTemplate(current, template, packages, installed)
            val status = if (plan.changes.isEmpty()) ProfileApplyStatus.SAVED else {
                applyAppTemplate(store, packageManager, GlobalContext.get().get(), template, packages, plan)
            }
            buildJsonObject {
                put("modified", Json.encodeToJsonElement(plan.changes.map { it.packageName }))
                put("unavailable", Json.encodeToJsonElement(plan.unavailable.sorted()))
                put("applyStatus", status.name)
            }
        }
        "profiles.options" -> request.page(options(request.kind), ::optionJson)
        "settings.get" -> settings()
        "device.get" -> Json.encodeToJsonElement(store.configuration.value.device)
        "device.scopes" -> {
            val configuration = store.configuration.value
            val required = configuration.environmentReplay?.requiredDeviceScopes ?: configuration.device.requiredDeviceScopes()
            Json.encodeToJsonElement(packageManager.deviceScopePackages(required).sorted())
        }
        "device.put" -> {
            val device = requireNotNull(request.device) { "A device profile is required" }
            val pending = GlobalContext.get().get<PendingScopeRequests>()
            runBlocking { FrameworkClient.saveAppSettings(store, packageManager, pending) { store.setDeviceProfile(device) } }
            Json.encodeToJsonElement(store.configuration.value.device)
        }
        "settings.profile.put" -> {
            val profile = requireNotNull(request.profile) { "A profile object is required" }
            val apply = runBlocking {
                FrameworkClient.saveAppSettings(store, packageManager) { store.setDefaultProfile(profile) }
            }
            settings(apply)
        }
        "settings.scope.put" -> {
            val scope = requireNotNull(request.scope) { "A scope object is required" }
            require((scope.allowlist.orEmpty() + scope.blocklist).all { packageNamePattern.matches(it) && AppScope.supports(it) }) {
                "Scope lists must contain eligible Android packages"
            }
            val apply = runBlocking {
                FrameworkClient.saveAppSettings(store, packageManager) { store.setAppScope(scope) }
            }
            settings(apply)
        }
        "settings.effective" -> effective(request.targetPackage())
        "replay.get" -> replayState()
        "camera.get", "camera.target", "camera.image", "camera.video", "camera.pattern", "camera.start", "camera.stop",
        "camera.clear-target", "camera.outputs" ->
            camera(request)
        "replay.start", "replay.stop" -> {
            val id = requireNotNull(request.recordId) { "A record ID is required" }
            val playback = GlobalContext.get().get<EnvironmentPlayback>()
            val apply = runBlocking {
                if (request.method == "replay.start") playback.start(id) else playback.stop(id)
            }
            replayState(apply)
        }
        "scope.request" -> {
            val packageName = request.targetPackage()
            require(store.isEnabled(packageName)) { "Package has no active profile in the current app scope" }
            FrameworkClient.requestScope(setOf(packageName))
            effective(packageName)
        }
        "camera.request-scope" -> {
            val packageName = request.targetPackage()
            require(AppScope.supports(packageName))
            packageManager.getPackageUid(packageName, 0)
            FrameworkClient.requestScope(setOf(packageName))
            effective(packageName)
        }
        "camera.release-scope" -> {
            val packageName = request.targetPackage()
            require(AppScope.supports(packageName) && store.cameraPreviewTarget != packageName &&
                store.configuration.value.cameraFor(packageName) == null)
            checkNotNull(ModuleStatus.service).removeScope(listOf(packageName))
            FrameworkClient.refreshScope()
            effective(packageName)
        }
        "scope.list" -> ModuleStatus.service?.let { request.page(it.scope.sorted(), ::JsonPrimitive) } ?: JsonNull
        "reload.targets" -> ModuleStatus.service?.let { service ->
            buildJsonArray { service.runningTargets.sortedBy { it.pid }.forEach { add(it.toJson()) } }
        } ?: JsonNull
        "reload.request" -> reload(request.pid)
        "reload.inspect" -> reload(request.pid, inspectInstallation = true)
        else -> throw IllegalArgumentException("Unknown method: ${request.method}")
    }

    private fun camera(request: DebugRequest): JsonElement = runBlocking {
        val settings = GlobalContext.get().get<VirtualCameraSettings>()
        if (request.method == "camera.outputs") return@runBlocking Json.encodeToJsonElement(settings.inspectOutputs())
        val apply = when (request.method) {
            "camera.target" -> { settings.selectTarget(request.targetPackage()); null }
            "camera.clear-target" -> { settings.selectTarget(null); null }
            "camera.image", "camera.video" -> {
                val context = GlobalContext.get().get<Context>()
                val name = requireNotNull(request.mediaName) { "A media filename is required" }
                require(name.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,119}"))) { "Invalid media filename" }
                val type = if (request.method == "camera.video") CameraMediaType.VIDEO else CameraMediaType.IMAGE
                settings.selectMedia(Uri.fromFile(File(File(context.cacheDir, "camera-debug"), name)), type)
                null
            }
            "camera.pattern" -> { settings.useTestPattern(); null }
            "camera.start" -> settings.start()
            "camera.stop" -> settings.stop()
            else -> null
        }
        val source = settings.selection.value
        buildJsonObject {
            put("targetPackage", source.packageName?.let(::JsonPrimitive) ?: JsonNull)
            put("mediaName", source.mediaName?.let(::JsonPrimitive) ?: JsonNull)
            put("mediaType", source.mediaType.name)
            val system = settings.systemStatus.value
            put("session", Json.encodeToJsonElement(system?.session ?: store.configuration.value.virtualCamera))
            system?.let { put("cameraServicePid", it.pid) }
            apply?.let { put("applyStatus", it.name) }
        }
    }

    private fun replayState(apply: ProfileApplyStatus? = null) = buildJsonObject {
        val replay = store.configuration.value.environmentReplay
        put("recordId", replay?.recordId?.let(::JsonPrimitive) ?: JsonNull)
        replay?.let {
            put("recordedAt", it.recordedAt)
            put("deviceScopes", Json.encodeToJsonElement(packageManager.deviceScopePackages(it.requiredDeviceScopes).sorted()))
        }
        apply?.let { put("applyStatus", it.name) }
    }

    private fun reload(pid: Int?, inspectInstallation: Boolean = false): JsonElement {
        require(pid != null && pid > 0) { "A positive process ID is required" }
        val service = checkNotNull(ModuleStatus.service) { "Framework service unavailable" }
        val target = requireNotNull(service.runningTargets.firstOrNull { it.pid == pid }) {
            "Process $pid has no running Guise module"
        }
        val reload = runBlocking { FrameworkClient.reloadForDiagnostics(service, target, inspectInstallation) }
        val result = checkNotNull(reload.reply.getOrThrow()) {
            "Timed out waiting for framework reload"
        }
        return buildJsonObject {
            put("target", target.toJson())
            put("status", result.status().name)
            result.message()?.let { put("message", it) }
            if (inspectInstallation) put("installation", Json.encodeToJsonElement(reload.installation))
        }
    }

    private fun HookedTarget.toJson() = toFrameworkProcess().toJson()

    private fun FrameworkProcess.toJson() = buildJsonObject {
        put("pid", pid)
        put("uid", uid)
        put("processName", processName)
        put("versionCode", versionCode)
        put("state", state.name)
    }

    private fun status() = buildJsonObject {
        put("apiVersion", 1)
        put("applicationId", BuildConfig.APPLICATION_ID)
        put("versionName", BuildConfig.VERSION_NAME)
        put("moduleActive", ModuleStatus.isModuleActive)
        put("framework", ModuleStatus.service?.let { service ->
            buildJsonObject {
                put("name", service.frameworkName)
                put("version", service.frameworkVersion)
                put("apiVersion", service.apiVersion)
            }
        } ?: JsonNull)
    }

    private fun listApps(request: DebugRequest): JsonElement {
        val mode = when (request.kind) {
            null, "all" -> AppScanner.ScanMode.ALL
            "user" -> AppScanner.ScanMode.USER
            "system" -> AppScanner.ScanMode.SYSTEM
            else -> throw IllegalArgumentException("Use all, user, or system for kind")
        }
        val query = request.query.orEmpty()
        val matches = runBlocking { apps.scanAppsAsUser(mode) }
            .filter { it.name.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
            .sortedBy { it.packageName }
        return request.page(matches) { it.toJson() }
    }

    private fun readProfile(packageName: String, apply: ProfileApplyStatus? = null) = buildJsonObject {
        val profile = store.get(packageName)
        put("packageName", packageName)
        put("configured", profile.isAvailable)
        put("profile", Json.encodeToJsonElement(profile))
        apply?.let { put("applyStatus", it.name) }
    }

    private fun saveProfile(packageName: String, profile: HookProfiles): JsonElement {
        require(AppScope.supports(packageName)) { "Package cannot be configured" }
        if (profile.isAvailable) {
            require(apps.getAppAsUser(packageName) != null) { "Package is not in the app list" }
        }
        val scopeRequests = GlobalContext.get().get<PendingScopeRequests>()
        val apply = runBlocking {
            FrameworkClient.saveProfile(store, profile.copy(packageName = packageName), packageManager, scopeRequests)
        }
        return readProfile(packageName, apply)
    }

    private fun settings(apply: ProfileApplyStatus? = null) = buildJsonObject {
        val configuration = store.configuration.value
        put("profile", Json.encodeToJsonElement(configuration.profile))
        put("scope", Json.encodeToJsonElement(configuration.scope.copy(allowlist = configuration.allowedPackages)))
        put("overrideCount", configuration.overrides.size)
        apply?.let { put("applyStatus", it.name) }
    }

    private fun effective(packageName: String) = buildJsonObject {
        val configuration = store.configuration.value
        put("packageName", packageName)
        put("matches", configuration.matches(packageName))
        put("approved", ModuleStatus.service?.let { JsonPrimitive(packageName in it.scope) } ?: JsonNull)
        put("profile", Json.encodeToJsonElement(configuration.effectiveProfile(packageName)))
    }

    private fun options(kind: String?): List<ProfileSuggest<*>> {
        val choices: ProfilesSuggestRepo_Enum by lazy { GlobalContext.get().get() }
        return when (kind) {
            "characteristics" -> choices.characteristics
            "language" -> choices.language
            "boolean" -> choices.boolean
            "network" -> GlobalContext.get().get<NetworkType>().get()
            "mobile-network" -> MobileNetworkTypeRepo.get()
            "android-id" -> AndroidIdRandomRepo.generate(6).toList()
            "imei" -> ImeiRandomRepo.generate(6).toList()
            "meid" -> MeidRandomRepo.generate(6).toList()
            "imsi" -> ImsiRandomRepo.generate(6).toList()
            "iccid" -> IccidRandomRepo.generate(6).toList()
            "gaid", "oaid", "msa-aaid" -> AdvertisingIdRandomRepo.generate(6).toList()
            "serial" -> SerialNumberRandomRepo.generate(6).toList()
            "mac" -> MacAddressRandomRepo.generate(6).toList()
            "timezone" -> choices.timezones
            else -> throw IllegalArgumentException("Unknown editor option kind")
        }
    }

    private fun optionJson(option: ProfileSuggest<*>) = buildJsonObject {
        put("label", option.label)
        put("value", when (val value = option.value) {
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            else -> JsonPrimitive(value.toString())
        })
    }

    private fun App.toJson() = buildJsonObject {
        put("name", name)
        put("packageName", packageName)
        put("versionName", versionName)
        put("versionCode", versionCode)
        put("system", isSystemApp)
    }

    private fun <T> DebugRequest.page(items: List<T>, encode: (T) -> JsonElement) = buildJsonObject {
        require(offset >= 0 && limit in 1..100) { "Use offset >= 0 and limit between 1 and 100" }
        val from = offset.coerceAtMost(items.size)
        val to = from + minOf(limit, items.size - from)
        put("total", items.size)
        put("nextOffset", if (to < items.size) JsonPrimitive(to) else JsonNull)
        put("items", buildJsonArray { items.subList(from, to).forEach { add(encode(it)) } })
    }
}
