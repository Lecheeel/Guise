package io.github.lecheeel.guise.hook.hooker

import android.content.pm.PackageInfo
import android.os.Parcel
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime

internal class PackageHooker(private val runtime: HookRuntime, private val profile: HookProfiles) {
    @Suppress("DEPRECATION")
    fun install() {
        if (profile.versionName == null && profile.versionCode == null) return
        runtime.after("android.app.ApplicationPackageManager", "getPackageInfo") { original, _ ->
            val info = original as? PackageInfo ?: return@after original
            if (info.packageName != runtime.packageName) return@after original
            val parcel = Parcel.obtain()
            try {
                info.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                PackageInfo.CREATOR.createFromParcel(parcel).apply {
                    profile.versionName?.let { versionName = it }
                    profile.versionCode?.let {
                        versionCode = it
                        if (android.os.Build.VERSION.SDK_INT >= 28) longVersionCode = it.toLong()
                    }
                }
            } finally {
                parcel.recycle()
            }
        }
        runtime.findClass("${runtime.packageName}.BuildConfig")?.let { type ->
            profile.versionName?.let { runtime.setStaticField(type, "VERSION_NAME", it) }
            profile.versionCode?.let { runtime.setStaticField(type, "VERSION_CODE", it) }
        }
    }
}
