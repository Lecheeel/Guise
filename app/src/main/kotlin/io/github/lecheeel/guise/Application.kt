package io.github.lecheeel.guise

import android.util.Log
import io.github.lecheeel.guise.hook.ModuleStatus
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

        startKoin {
            androidLogger()
            androidContext(this@Application)
            modules(
                commonModule,
                storeModule,
                viewModelModule,
                profileSuggestModule
            )
        }

        ModuleStatus.initialize(this)
    }

    companion object {
        const val TAG = "GuiseApplication"
    }
}