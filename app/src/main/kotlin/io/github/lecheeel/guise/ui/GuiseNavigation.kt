package io.github.lecheeel.guise.ui

import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import io.github.lecheeel.guise.ui.screen.environment.EnvironmentDetailRoute
import io.github.lecheeel.guise.ui.screen.environment.EnvironmentImportRoute
import io.github.lecheeel.guise.ui.screen.launch.AboutRoute
import io.github.lecheeel.guise.ui.screen.launch.AppearanceRoute
import io.github.lecheeel.guise.ui.screen.launch.AppScopeRoute
import io.github.lecheeel.guise.ui.screen.launch.AttributionDetailRoute
import io.github.lecheeel.guise.ui.screen.launch.AttributionsRoute
import io.github.lecheeel.guise.ui.screen.launch.EnvironmentRoute
import io.github.lecheeel.guise.ui.screen.launch.FrameworkDiagnosticsRoute
import io.github.lecheeel.guise.ui.screen.launch.HookInstallationRoute
import io.github.lecheeel.guise.ui.screen.launch.MainScreen
import io.github.lecheeel.guise.ui.screen.launch.ProfileBackupRoute
import io.github.lecheeel.guise.ui.screen.launch.SettingsRoute
import io.github.lecheeel.guise.ui.screen.launch.ThemeColorRoute
import io.github.lecheeel.guise.ui.screen.launch.UpdatesRoute
import io.github.lecheeel.guise.ui.screen.launch.VirtualCameraRoute
import io.github.lecheeel.guise.ui.screen.launch.home.HomeRoute
import io.github.lecheeel.guise.ui.screen.profile.AppProfileReviseRoute
import io.github.lecheeel.guise.ui.screen.profile.DefaultProfileRoute
import io.github.lecheeel.guise.ui.screen.profile.DeviceProfileRoute
import io.github.lecheeel.guise.ui.screen.profile.editor.BuildFingerprintImportRoute
import io.github.lecheeel.guise.ui.screen.profile.editor.DeviceCatalogBrandsRoute
import io.github.lecheeel.guise.ui.screen.profile.editor.DeviceCatalogPreviewRoute
import io.github.lecheeel.guise.ui.screen.profile.editor.DeviceCatalogRoute
import io.github.lecheeel.guise.ui.screen.profile.template.AppTemplateReviewRoute
import io.github.lecheeel.guise.ui.screen.profile.template.AppTemplateTargetsRoute
import io.github.lecheeel.guise.ui.screen.profile.template.ProfileTemplateHiddenRoute
import io.github.lecheeel.guise.ui.screen.profile.template.ProfileTemplateImportReviewRoute
import io.github.lecheeel.guise.ui.screen.profile.template.ProfileTemplateReviseRoute
import io.github.lecheeel.guise.ui.screen.profile.template.ProfileTemplatePreviewRoute
import io.github.lecheeel.guise.ui.screen.profile.template.ProfileTemplateScannerRoute
import io.github.lecheeel.guise.ui.screen.profile.template.ProfileTemplatesRoute
import kotlinx.serialization.Serializable

@Serializable internal data object DashboardDestination
@Serializable internal data object SettingsDestination
@Serializable internal data object AppearanceDestination
@Serializable internal data object ThemeColorDestination
@Serializable internal data object AboutDestination
@Serializable internal data object AttributionsDestination
@Serializable internal data class AttributionDestination(val id: String)
@Serializable internal data object ProfileBackupDestination
@Serializable internal data object FrameworkDiagnosticsDestination
@Serializable internal data class HookInstallationDestination(val pid: Int, val uid: Int, val processName: String)
@Serializable internal data object UpdatesDestination
@Serializable internal data object VirtualCameraDestination
@Serializable internal data object EnvironmentDestination
@Serializable internal data class EnvironmentDetailDestination(val recordId: String)
@Serializable internal data class EnvironmentImportDestination(val documentUri: String)
@Serializable internal data object AppScopeDestination
@Serializable internal data object AppOverridesDestination
@Serializable internal data class AppProfileDestination(val packageName: String)
@Serializable internal data object DefaultProfileDestination
@Serializable internal data object DeviceProfileDestination
@Serializable internal data object DeviceCatalogDestination
@Serializable internal data class DeviceCatalogBrandsDestination(val selected: String? = null)
@Serializable internal data class DeviceCatalogPreviewDestination(val deviceId: Long)
@Serializable internal data object BuildFingerprintImportDestination
@Serializable internal data class ProfileTemplatesDestination(val device: Boolean, val standalone: Boolean = false)
@Serializable internal data class ProfileTemplatePreviewDestination(val id: String, val builtIn: Boolean)
@Serializable internal data class ProfileTemplateReviseDestination(val id: String)
@Serializable internal data object ProfileTemplateScannerDestination
@Serializable internal data object ProfileTemplateImportReviewDestination
@Serializable internal data object ProfileTemplateHiddenDestination
@Serializable internal data object AppTemplateTargetsDestination
@Serializable internal data object AppTemplateReviewDestination

internal enum class NavigationMotion { FULL, REDUCED, NONE }

internal val LocalNavigationMotion = compositionLocalOf { NavigationMotion.FULL }

@Composable
internal fun GuiseNavHost(navController: NavHostController, modifier: Modifier = Modifier) {
    val motion = LocalNavigationMotion.current
    NavHost(
        navController = navController,
        startDestination = DashboardDestination,
        modifier = modifier,
        enterTransition = {
            when (motion) {
                NavigationMotion.FULL -> slideIntoContainer(SlideDirection.Start, tween(220)) { it / 8 } + fadeIn(tween(180))
                NavigationMotion.REDUCED -> fadeIn(tween(160))
                NavigationMotion.NONE -> EnterTransition.None
            }
        },
        exitTransition = { if (motion == NavigationMotion.NONE) ExitTransition.None else fadeOut(tween(160)) },
        popEnterTransition = { if (motion == NavigationMotion.NONE) EnterTransition.None else fadeIn(tween(200)) },
        popExitTransition = {
            when (motion) {
                NavigationMotion.FULL -> slideOutOfContainer(SlideDirection.End, tween(200)) { it / 8 } + fadeOut(tween(160))
                NavigationMotion.REDUCED -> fadeOut(tween(160))
                NavigationMotion.NONE -> ExitTransition.None
            }
        },
        predictivePopEnterTransition = { edge ->
            if (motion == NavigationMotion.FULL) {
                slideIntoContainer(backDirection(edge), tween(240, easing = LinearEasing)) { it / 12 } +
                    scaleIn(tween(240, easing = LinearEasing), initialScale = 0.97f) +
                    fadeIn(tween(240, easing = LinearEasing), initialAlpha = 0.86f)
            } else EnterTransition.None
        },
        predictivePopExitTransition = { edge ->
            when (motion) {
                NavigationMotion.FULL -> slideOutOfContainer(backDirection(edge), tween(240, easing = LinearEasing))
                NavigationMotion.REDUCED -> fadeOut(tween(240, easing = LinearEasing))
                NavigationMotion.NONE -> ExitTransition.None
            }
        },
    ) {
        composable<DashboardDestination> { MainScreen() }
        composable<SettingsDestination> { SettingsRoute() }
        composable<AppearanceDestination> { AppearanceRoute() }
        composable<ThemeColorDestination> { ThemeColorRoute() }
        composable<AboutDestination> { AboutRoute() }
        composable<AttributionsDestination> { AttributionsRoute() }
        composable<AttributionDestination> { AttributionDetailRoute(it.toRoute<AttributionDestination>().id) }
        composable<ProfileBackupDestination> { ProfileBackupRoute() }
        composable<FrameworkDiagnosticsDestination> { FrameworkDiagnosticsRoute() }
        composable<HookInstallationDestination> { HookInstallationRoute(it) }
        composable<UpdatesDestination> { UpdatesRoute() }
        composable<VirtualCameraDestination> { VirtualCameraRoute() }
        composable<EnvironmentDestination> { EnvironmentRoute() }
        composable<EnvironmentDetailDestination> { EnvironmentDetailRoute(it.toRoute<EnvironmentDetailDestination>().recordId) }
        composable<EnvironmentImportDestination> { EnvironmentImportRoute(it) }
        composable<AppScopeDestination> { AppScopeRoute() }
        composable<AppOverridesDestination> { HomeRoute() }
        composable<AppProfileDestination> { AppProfileReviseRoute(it.toRoute<AppProfileDestination>().packageName) }
        composable<DefaultProfileDestination> { DefaultProfileRoute() }
        composable<DeviceProfileDestination> { DeviceProfileRoute() }
        composable<DeviceCatalogDestination> { DeviceCatalogRoute(it) }
        composable<DeviceCatalogBrandsDestination> { DeviceCatalogBrandsRoute(it.toRoute<DeviceCatalogBrandsDestination>().selected) }
        composable<DeviceCatalogPreviewDestination> { DeviceCatalogPreviewRoute(it, it.toRoute<DeviceCatalogPreviewDestination>().deviceId) }
        composable<BuildFingerprintImportDestination> { BuildFingerprintImportRoute(it) }
        composable<ProfileTemplatesDestination> { ProfileTemplatesRoute(it) }
        composable<ProfileTemplatePreviewDestination> { ProfileTemplatePreviewRoute(it) }
        composable<ProfileTemplateReviseDestination> { ProfileTemplateReviseRoute(it) }
        composable<ProfileTemplateScannerDestination> { ProfileTemplateScannerRoute(it) }
        composable<ProfileTemplateImportReviewDestination> { ProfileTemplateImportReviewRoute(it) }
        composable<ProfileTemplateHiddenDestination> { ProfileTemplateHiddenRoute(it) }
        composable<AppTemplateTargetsDestination> { AppTemplateTargetsRoute(it) }
        composable<AppTemplateReviewDestination> { AppTemplateReviewRoute(it) }
    }
}

private fun backDirection(edge: Int) =
    if (edge == BackEventCompat.EDGE_RIGHT) SlideDirection.Left else SlideDirection.Right
