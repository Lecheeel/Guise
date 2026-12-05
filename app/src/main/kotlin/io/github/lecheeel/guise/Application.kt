package io.github.lecheeel.guise

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import android.os.UserManager
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.injection.commonModule
import io.github.lecheeel.guise.injection.profileSuggestModule
import io.github.lecheeel.guise.injection.storeModule
import io.github.lecheeel.guise.injection.viewModelModule
import io.github.lecheeel.guise.util.MY_USER_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin


typealias AndroidApplication = android.app.Application

class Application : AndroidApplication() {
    private val frameworkScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        if (Build.VERSION.SDK_INT >= 33 && getSystemService(UserManager::class.java)?.isUserUnlocked == true) {
            removeRetiredAppLanguage()
        }

        Log.d(TAG, "uid: $MY_USER_ID")
        Log.d(TAG, "module_active: ${ModuleStatus.isModuleActive}")

        val koin = startKoin {
            androidLogger()
            androidContext(this@Application)
            modules(
                commonModule,
                storeModule,
                viewModelModule,
                profileSuggestModule
            )
        }.koin

        FrameworkClient.setActivityLog(koin.get())
        frameworkScope.launch {
            FrameworkClient.unapprovedScopes.collect { result ->
                try {
                    if (ModuleStatus.service === result.service) {
                        koin.get<PendingScopeRequests>().onRequestUnapproved(result.packages)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Could not update scope request results", error)
                }
            }
        }
        frameworkScope.launch {
            FrameworkClient.approvedPackages.filterNotNull().collect {
                try {
                    koin.get<PendingScopeRequests>().onScopeUpdated()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Could not reconcile pending scope approvals", error)
                }
            }
        }
        ModuleStatus.initialize(
            this,
            onConnected = { service ->
                FrameworkClient.onFrameworkConnected(koin.get<ModuleStore.Hooker>(), packageManager, service)
                koin.get<PendingScopeRequests>().onFrameworkAvailable()
            },
            onDisconnected = FrameworkClient::onFrameworkDisconnected,
        )
    }

    @RequiresApi(33)
    private fun removeRetiredAppLanguage() {
        val manager = getSystemService(LocaleManager::class.java) ?: return
        val locales = manager.applicationLocales
        val retained = (0 until locales.size()).mapNotNull { locales[it]?.takeUnless { locale -> locale.language == "ar" } }
        if (retained.size != locales.size()) manager.applicationLocales = LocaleList(*retained.toTypedArray())
    }

    companion object {
        const val TAG = "GuiseApplication"
    }
}
