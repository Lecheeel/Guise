package io.github.lecheeel.guise.injection

import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.data.repository.profile.NetworkType
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo_Enum
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.hook.store.impl.SharedPreferenceModuleStore
import io.github.lecheeel.guise.ui.screen.launch.home.HomeViewModel
import io.github.lecheeel.guise.ui.screen.launch.person.PersonViewModel
import io.github.lecheeel.guise.ui.screen.profile.AppProfileReviseViewModel
import io.github.lecheeel.guise.util.app.AppScanner
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val commonModule = module {
    // Provide the AppScanner
    single<AppScanner> {
        AppScanner(
            androidContext().packageManager,
            setOf(
                BuildConfig.APPLICATION_ID,
                "android"
            )
        )
    }
}

val storeModule = module {
    // Provide the AppsStore
    single<AppsStore> {
        AppsStore(appScanner = get())
    }
    // ModuleStore
    single<ModuleStore.Hooker> {
        SharedPreferenceModuleStore.Hooker(androidContext())
    }
}

val profileSuggestModule = module {
    single {
        ProfilesSuggestRepo_Enum(androidContext())
    }
    single {
        NetworkType(androidContext())
    }
}

val viewModelModule = module {
    viewModelOf(::HomeViewModel)
    viewModelOf(::AppProfileReviseViewModel)
    viewModelOf(::PersonViewModel)
}