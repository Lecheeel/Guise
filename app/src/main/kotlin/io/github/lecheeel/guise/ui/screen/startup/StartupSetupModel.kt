package io.github.lecheeel.guise.ui.screen.startup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

internal enum class StartupStep {
    WELCOME, FRAMEWORK, ROOT, PERMISSIONS, APP_LIST, UPDATES, BATTERY_EXEMPTION, BACKGROUND_RESTRICTION, READY,
}

internal class StartupSetupModel(private val access: StartupAccess) : ViewModel() {
    val frameworkActive = access.frameworkActive
    private val returning = access.previouslyCompleted
    var started by mutableStateOf(returning)
        private set
    var admitted by mutableStateOf(false)
        private set
    var permissions by mutableStateOf(access.permissions())
        private set
    var root by mutableStateOf(StartupRoot.UNCHECKED)
        private set
    var checkingRoot by mutableStateOf(false)
        private set
    var offerPermissionRequest by mutableStateOf(false)
        private set
    var grantAttempted by mutableStateOf(false)
        private set

    fun step(frameworkReady: Boolean): StartupStep = when {
        !started -> StartupStep.WELCOME
        !frameworkReady -> StartupStep.FRAMEWORK
        root == StartupRoot.UNCHECKED || root == StartupRoot.DENIED -> StartupStep.ROOT
        permissions.missing.isNotEmpty() -> StartupStep.PERMISSIONS
        root == StartupRoot.APP_LIST_BLOCKED -> StartupStep.APP_LIST
        !permissions.canInstallUpdates -> StartupStep.UPDATES
        !permissions.batteryExempt -> StartupStep.BATTERY_EXEMPTION
        permissions.backgroundRestricted -> StartupStep.BACKGROUND_RESTRICTION
        else -> StartupStep.READY
    }

    fun begin() { started = true }

    fun refreshPermissions() { permissions = access.permissions() }

    fun dismissPermissionRequest() { offerPermissionRequest = false }

    fun checkInitialRoot() {
        if (step(frameworkActive.value) == StartupStep.ROOT && root == StartupRoot.UNCHECKED) {
            checkRoot(grantPermissions = !returning)
        }
    }

    fun checkRoot(grantPermissions: Boolean) {
        if (checkingRoot || !frameworkActive.value) return
        if (grantPermissions) grantAttempted = true
        checkingRoot = true
        viewModelScope.launch {
            try {
                root = access.checkRoot(grantPermissions)
                refreshPermissions()
                offerPermissionRequest = grantPermissions && permissions.missing.isNotEmpty()
            } finally {
                checkingRoot = false
            }
        }
    }

    fun enter() {
        refreshPermissions()
        if (!checkingRoot && step(frameworkActive.value) == StartupStep.READY) {
            access.markCompleted()
            admitted = true
        }
    }
}
