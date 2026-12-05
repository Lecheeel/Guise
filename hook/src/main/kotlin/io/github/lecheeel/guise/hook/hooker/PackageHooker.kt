package io.github.lecheeel.guise.hook.hooker

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.VersionedPackage
import android.os.Build
import android.os.Parcel
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.lang.reflect.Method

internal class PackageHooker(private val runtime: HookRuntime, private val profile: HookProfiles) {
    fun install() {
        if (profile.versionName == null && profile.versionCode == null) return
        runtime.methods("android.app.ApplicationPackageManager", "getPackageInfo")
            .filter(::isPackageInfoQuery)
            .forEach { method ->
                runtime.after(method) { original, _ ->
                    val info = original as? PackageInfo ?: return@after original
                    if (info.packageName == runtime.packageName) {
                        applyVersion(info)
                    } else {
                        info
                    }
                }
            }

        runtime.findClass("${runtime.packageName}.BuildConfig")?.let { type ->
            profile.versionName?.let { runtime.setStaticField(type, "VERSION_NAME", it) }
            profile.versionCode?.let { updateBuildConfigCode(type, it) }
        }
    }

    private fun isPackageInfoQuery(method: Method): Boolean {
        val parameters = method.parameterTypes
        return parameters.size == 2 &&
            (parameters[0] == String::class.java || parameters[0] == VersionedPackage::class.java) &&
            (parameters[1] == Int::class.javaPrimitiveType ||
                Build.VERSION.SDK_INT >= 33 && parameters[1] == PackageManager.PackageInfoFlags::class.java)
    }

    @Suppress("DEPRECATION")
    private fun applyVersion(info: PackageInfo): PackageInfo {
        val name = profile.versionName
        val code = profile.versionCode
        val nameChanged = name != null && name != info.versionName
        val codeChanged = code != null && if (Build.VERSION.SDK_INT >= 28) {
            code != info.longVersionCode
        } else {
            code.toInt() != info.versionCode
        }
        // The int overloads can delegate to the flags overloads, which already returned a copy.
        if (!nameChanged && !codeChanged) return info

        val parcel = Parcel.obtain()
        try {
            info.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            return PackageInfo.CREATOR.createFromParcel(parcel).apply {
                if (name != null) versionName = name
                if (code != null) {
                    if (Build.VERSION.SDK_INT >= 28) longVersionCode = code
                    else versionCode = code.toInt()
                }
            }
        } finally {
            parcel.recycle()
        }
    }

    private fun updateBuildConfigCode(type: Class<*>, code: Long) {
        val fieldType = runCatching { type.getDeclaredField("VERSION_CODE") }
            .recoverCatching { type.getField("VERSION_CODE") }
            .getOrNull()?.type
        val value: Any = when (fieldType) {
            Long::class.javaPrimitiveType, Long::class.javaObjectType -> code
            Int::class.javaPrimitiveType, Int::class.javaObjectType -> code.toInt().takeIf { it.toLong() == code } ?: return
            else -> return
        }
        runtime.setStaticField(type, "VERSION_CODE", value)
    }
}
