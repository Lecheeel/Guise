package io.github.lecheeel.guise

import io.github.lecheeel.guise.ui.screen.startup.StartupAccess
import io.github.lecheeel.guise.ui.screen.startup.StartupPermissions
import io.github.lecheeel.guise.ui.screen.startup.StartupRoot
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.rules.ExternalResource
import org.koin.core.context.GlobalContext

class StartupAccessRule(completed: Boolean = true) : ExternalResource() {
    internal val access = TestStartupAccess(completed)
    private lateinit var original: StartupAccess

    override fun before() {
        val koin = GlobalContext.get()
        original = koin.get<StartupAccess>()
        koin.declare<StartupAccess>(access)
    }

    override fun after() {
        GlobalContext.get().declare(original)
    }
}

internal class TestStartupAccess(completed: Boolean) : StartupAccess {
    override val frameworkActive = MutableStateFlow(true)
    @Volatile override var previouslyCompleted = completed
    @Volatile var rootResult = StartupRoot.VERIFIED
    @Volatile var permissionResult = StartupPermissions(
        emptyList(), canInstallUpdates = true, batteryExempt = true, backgroundRestricted = false,
    )
    @Volatile var grantedWithRoot = false

    override fun permissions() = permissionResult

    override suspend fun checkRoot(grantPermissions: Boolean): StartupRoot {
        grantedWithRoot = grantPermissions
        return rootResult
    }

    override fun markCompleted() {
        previouslyCompleted = true
    }
}
