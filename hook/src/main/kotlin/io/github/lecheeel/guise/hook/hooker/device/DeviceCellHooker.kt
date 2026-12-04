package io.github.lecheeel.guise.hook.hooker.device

import android.os.Binder
import android.os.Parcel
import android.os.Parcelable
import android.os.Process
import android.telephony.CellIdentity
import android.telephony.CellInfo
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ReplayCell
import io.github.lecheeel.guise.hook.util.HookRuntime

/** Transform authorized results, including background callbacks, using detached Parcelable copies. */
@RequiresApi(30)
internal class DeviceCellHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
) {
    fun installPhone() {
        val phone = "com.android.phone.PhoneInterfaceManager"
        runtime.after(phone, "getAllCellInfo", "getCellLocation") { value, _ ->
            if (Binder.getCallingUid() != Process.myUid()) overlay(value) else value
        }
        installCallback("android.telephony.ICellInfoCallback\$Stub\$Proxy", "onCellInfo")
        installCallback("com.android.internal.telephony.ICellInfoCallback\$Stub\$Proxy", "onCellInfo")
    }

    fun installSystem() {
        installCallback("com.android.internal.telephony.IPhoneStateListener\$Stub\$Proxy",
            "onCellInfoChanged", "onCellLocationChanged")
    }

    private fun installCallback(type: String, vararg names: String) {
        runtime.methods(type, *names).filter { it.parameterCount >= 1 }.forEach { method ->
            runtime.before(method) { chain ->
                val original = chain.args[0]
                val updated = overlay(original)
                if (updated === original) null else chain.args.toTypedArray().also { it[0] = updated }
            }
        }
    }

    private fun overlay(value: Any?): Any? {
        val configuration = source.configuration
        val profile = configuration.profile
        if (profile.disableCellLocation) {
            return when (value) {
                is List<*> -> emptyList<CellInfo>()
                is CellIdentity -> null
                else -> value
            }
        }
        val replay = configuration.replay
        if (replay != null) return replay.cell?.let { overlayReplay(value, it, profile) } ?: value
        if (profile.cid == null && profile.lac == null && profile.pci == null &&
            profile.networkOperator == null && profile.simOperator == null
        ) return value
        return when (value) {
            is CellIdentity -> detached(value, CellIdentity.CREATOR).also { setIdentity(it, profile) }
            is List<*> -> if (value.isEmpty()) value else value.map { item ->
                if (item !is CellInfo) item
                else detached(item, CellInfo.CREATOR).also { setIdentity(it.cellIdentity, profile) }
            }
            else -> value
        }
    }

    private fun overlayReplay(value: Any?, cell: ReplayCell, profile: HookProfiles): Any? {
        val type = when (cell.radio) {
            "NR" -> "CellIdentityNr"
            "LTE" -> "CellIdentityLte"
            "GSM" -> "CellIdentityGsm"
            "WCDMA" -> "CellIdentityWcdma"
            "TD-SCDMA" -> "CellIdentityTdscdma"
            else -> return value
        }
        return when (value) {
            is CellIdentity -> if (value.javaClass.simpleName == type) {
                detached(value, CellIdentity.CREATOR).also { setIdentity(it, profile, cell.operatorCode) }
            } else value
            is List<*> -> {
                val index = value.indexOfFirst { it is CellInfo && it.isRegistered && it.cellIdentity.javaClass.simpleName == type }
                if (index < 0) return value
                val item = value[index] as CellInfo
                value.toMutableList().apply {
                    this[index] = detached(item, CellInfo.CREATOR).also { setIdentity(it.cellIdentity, profile, cell.operatorCode) }
                }
            }
            else -> value
        }
    }

    private fun setIdentity(identity: CellIdentity, profile: HookProfiles, operatorCode: String? = profile.networkOperator ?: profile.simOperator) {
        fun int(field: String, value: Long?, max: Long) {
            if (value == null || value !in 0..max) return
            identity.javaClass.getDeclaredField(field).apply {
                isAccessible = true
                if (getInt(identity) != Int.MAX_VALUE) setInt(identity, value.toInt())
            }
        }
        when (identity.javaClass.simpleName) {
            "CellIdentityNr" -> {
                profile.cid?.takeIf { it in 0..68_719_476_735L }?.let { id ->
                    identity.javaClass.getDeclaredField("mNci").apply {
                        isAccessible = true
                        if (getLong(identity) != Long.MAX_VALUE) setLong(identity, id)
                    }
                }
                int("mTac", profile.lac?.toLong(), 0xFFFFFF)
                int("mPci", profile.pci?.toLong(), 1007)
            }
            "CellIdentityLte" -> {
                int("mCi", profile.cid, 0xFFFFFFF)
                int("mTac", profile.lac?.toLong(), 0xFFFF)
                int("mPci", profile.pci?.toLong(), 503)
            }
            "CellIdentityGsm", "CellIdentityWcdma", "CellIdentityTdscdma" -> {
                val maxCid = if (identity.javaClass.simpleName == "CellIdentityGsm") 0xFFFFL else 0xFFFFFFFL
                int("mCid", profile.cid, maxCid)
                int("mLac", profile.lac?.toLong(), 0xFFFF)
            }
            else -> return
        }
        val operator = operatorCode
            ?.takeIf { it.length in 5..6 && it.all { digit -> digit in '0'..'9' } } ?: return
        fun plmn(field: String, value: String) {
            CellIdentity::class.java.getDeclaredField(field).apply {
                isAccessible = true
                if (get(identity) != null) set(identity, value)
            }
        }
        plmn("mMccStr", operator.take(3))
        plmn("mMncStr", operator.drop(3))
    }

    private fun <T : Parcelable> detached(original: T, creator: Parcelable.Creator<T>): T {
        val parcel = Parcel.obtain()
        try {
            original.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            return creator.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }
}
