package io.github.lecheeel.guise.ui.screen.startup

import android.Manifest.permission
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.Process
import androidx.core.content.edit
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.data.environment.environmentPermissions
import io.github.lecheeel.guise.data.environment.hasPermission
import io.github.lecheeel.guise.hook.ModuleStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.util.concurrent.TimeUnit

internal interface StartupAccess {
    val frameworkActive: StateFlow<Boolean>
    val previouslyCompleted: Boolean
    fun permissions(): StartupPermissions
    suspend fun checkRoot(grantPermissions: Boolean): StartupRoot
    fun markCompleted()
}

internal data class StartupPermissions(
    val missing: List<String>,
    val canInstallUpdates: Boolean,
    val batteryExempt: Boolean,
    val backgroundRestricted: Boolean,
)

internal enum class StartupRoot { UNCHECKED, DENIED, VERIFIED, APP_LIST_BLOCKED }

internal class AndroidStartupAccess(private val context: Context) : StartupAccess {
    private val preferences = context.getSharedPreferences("guise.startup", Context.MODE_PRIVATE)
    private val runtimePermissions = buildList {
        addAll(environmentPermissions())
        add(permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(permission.POST_NOTIFICATIONS)
    }

    override val frameworkActive = ModuleStatus.active
    override val previouslyCompleted get() = preferences.getBoolean("complete", false)

    override fun permissions() = StartupPermissions(
        missing = runtimePermissions.filterNot(context::hasPermission),
        canInstallUpdates = BuildConfig.DEBUG || context.packageManager.canRequestPackageInstalls(),
        batteryExempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
        backgroundRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
    )

    override fun markCompleted() {
        if (!previouslyCompleted) preferences.edit { putBoolean("complete", true) }
    }

    override suspend fun checkRoot(grantPermissions: Boolean): StartupRoot = runInterruptible(Dispatchers.IO) {
        val packageName = context.packageName
        // Android encodes the app's user in the upper part of the UID. This also handles secondary users.
        val userId = Process.myUid() / 100_000
        val checkAppList = "cmd appops get --user $userId $packageName 10022"
        val script = buildString {
            appendLine("[ \"\$(id -u)\" = 0 ] || exit 1")
            appendLine("echo guise-root-verified")
            if (grantPermissions) {
                val pending = permissions()
                for (missing in pending.missing) {
                    appendLine("pm grant --user $userId $packageName $missing >/dev/null 2>&1")
                }
                if (!pending.batteryExempt) {
                    appendLine("cmd deviceidle whitelist +$packageName >/dev/null 2>&1")
                }
                if (pending.backgroundRestricted) {
                    appendLine("cmd appops set --user $userId $packageName RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1")
                }
            }
            // Only use the OEM app-list operation on MIUI/HyperOS when the ROM recognizes it.
            appendLine("if [ -n \"\$(getprop ro.miui.ui.version.name)\$(getprop ro.mi.os.version.name)\" ]; then")
            appendLine("  mode=\$($checkAppList 2>/dev/null) && case \"\$mode\" in")
            appendLine("    'MIUIOP(10022): allow'*) ;;")
            appendLine("    'MIUIOP(10022): '*|'No operations.')")
            if (grantPermissions) {
                appendLine("      cmd appops set --user $userId $packageName 10022 allow >/dev/null 2>&1")
                appendLine("      $checkAppList 2>/dev/null | grep -qF 'MIUIOP(10022): allow' || exit 2")
            } else {
                appendLine("      exit 2")
            }
            appendLine("      ;;")
            appendLine("  esac")
            appendLine("fi")
            appendLine("exit 0")
        }

        val child = try {
            ProcessBuilder("su", "-c", script).redirectErrorStream(true).start()
        } catch (_: IOException) {
            return@runInterruptible StartupRoot.DENIED
        }
        try {
            val finished = child.waitFor(45, TimeUnit.SECONDS)
            val verified = finished && child.inputStream.bufferedReader().useLines { lines ->
                lines.any { it == "guise-root-verified" }
            }
            when {
                !verified -> StartupRoot.DENIED
                child.exitValue() == 0 -> StartupRoot.VERIFIED
                child.exitValue() == 2 -> StartupRoot.APP_LIST_BLOCKED
                else -> StartupRoot.DENIED
            }
        } catch (_: IOException) {
            StartupRoot.DENIED
        } finally {
            if (child.isAlive) child.destroyForcibly()
            child.inputStream.close()
            child.outputStream.close()
        }
    }
}
