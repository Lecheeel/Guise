package io.github.lecheeel.guise.injection

import android.content.Context
import android.os.Build
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.client.FrameworkActivityLog
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.client.deviceScopePackages
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.data.camera.RootCameraBackend
import io.github.lecheeel.guise.data.camera.VirtualCameraSettings
import io.github.lecheeel.guise.data.environment.EnvironmentPlayback
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.data.repository.profile.BuiltInTemplateVisibility
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.NetworkType
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo_Enum
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.ui.screen.launch.home.HomeViewModel
import io.github.lecheeel.guise.ui.screen.startup.AndroidStartupAccess
import io.github.lecheeel.guise.ui.screen.startup.StartupAccess
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import io.github.lecheeel.guise.update.GithubUpdates
import io.github.lecheeel.guise.update.UpdateChecks
import io.github.lecheeel.guise.update.UpdateDownloads
import io.github.lecheeel.guise.update.apkAbis
import io.github.lecheeel.guise.util.app.AppScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import java.io.File

val commonModule = module {
    single<StartupAccess> { AndroidStartupAccess(androidContext()) }
    // Provide the AppScanner
    single<AppScanner> {
        AppScanner(
            androidContext(),
            setOf(
                BuildConfig.APPLICATION_ID,
                "android"
            )
        )
    }
}

val storeModule = module {
    single { AppearancePreferences(androidContext()) }
    single { EnvironmentStore(androidContext()) }
    single { EnvironmentPlayback(get(), get(), androidContext().packageManager, get()) }
    single { RootCameraBackend(androidContext()) }
    single { VirtualCameraSettings(androidContext(), get(), get()) }
    single { ProfileTemplateStore(androidContext()) }
    single { BuiltInTemplateVisibility(androidContext()) }
    single {
        val context = androidContext()
        FrameworkActivityLog {
            context.getSharedPreferences(SharedPreferenceModuleStore.FRAMEWORK_STATE, Context.MODE_PRIVATE)
        }
    }
    single { FrameworkDiagnosticsReader(androidContext(), get(), get(), get()) }
    single {
        val context = androidContext()
        val store = get<ModuleStore.Hooker>()
        val packageManager = context.packageManager
        PendingScopeRequests(
            context.getSharedPreferences(SharedPreferenceModuleStore.FRAMEWORK_STATE, Context.MODE_PRIVATE),
            configuration = { store.configuration.value },
            isInstalled = { packageName ->
                runCatching { packageManager.getPackageUid(packageName, 0) }.isSuccess
            },
            resolveDeviceScopes = { packageManager.deviceScopePackages(it) },
            approvedScopes = { FrameworkClient.approvedPackages.value.orEmpty() },
            submit = FrameworkClient::submitPendingScopes,
            requestedScopes = { FrameworkClient.requestedPackages.value },
        )
    }
    single { GithubUpdates(BuildConfig.RELEASE_CERTIFICATE_SHA256) }
    single {
        val context = androidContext()
        val source = get<GithubUpdates>()
        val installedAbi by lazy {
            runCatching { apkAbis(File(context.applicationInfo.sourceDir)).singleOrNull() }.getOrNull()
        }
        UpdateChecks(
            preferences = context.getSharedPreferences("guise.update-checks", Context.MODE_PRIVATE),
            installedCode = BuildConfig.VERSION_CODE.toLong(),
            query = {
                source.check(
                    allowPrereleases = '-' in BuildConfig.VERSION_NAME.removeSuffix("-debug"),
                    installedCode = BuildConfig.VERSION_CODE.toLong(),
                    supportedAbis = Build.SUPPORTED_ABIS.toList(),
                    installedAbi = withContext(Dispatchers.IO) { installedAbi },
                )
            },
        )
    }
    single { UpdateDownloads(androidContext()) }
    // Provide the AppsStore
    single<AppsStore> {
        AppsStore(appScanner = get(), context = androidContext())
    }
    // ModuleStore
    single<ModuleStore.Hooker> {
        SharedPreferenceModuleStore.Hooker(androidContext())
    }
}

val profileSuggestModule = module {
    single { DeviceCatalog(androidContext()) }
    single {
        ProfilesSuggestRepo_Enum(androidContext())
    }
    single {
        NetworkType(androidContext())
    }
}

val viewModelModule = module {
    viewModelOf(::HomeViewModel)
}
