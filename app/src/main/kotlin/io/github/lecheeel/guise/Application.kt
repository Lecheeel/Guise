package io.github.lecheeel.guise

import android.util.Log
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.injection.commonModule
import io.github.lecheeel.guise.injection.profileSuggestModule
import io.github.lecheeel.guise.injection.storeModule
import io.github.lecheeel.guise.injection.viewModelModule
import io.github.lecheeel.guise.util.MY_USER_ID
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin


typealias AndroidApplication = android.app.Application

class Application : AndroidApplication() {

    override fun onCreate() {
        super.onCreate()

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
        ModuleStatus.initialize(
            this,
            onConnected = { service ->
                FrameworkClient.onFrameworkConnected(koin.get<ModuleStore.Hooker>(), packageManager, service)
                koin.get<PendingScopeRequests>().onFrameworkAvailable()
            },
            onDisconnected = FrameworkClient::onFrameworkDisconnected,
        )
    }

    companion object {
        const val TAG = "GuiseApplication"
    }
}
