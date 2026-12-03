package io.github.lecheeel.guise.debug

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Base64
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class DebugProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        // ContentProvider.call does not enforce read/write permissions on its own.
        val uid = Binder.getCallingUid()
        if (uid != SHELL_UID && uid != ROOT_UID) {
            throw SecurityException("Guise Debug API requires ADB shell or root")
        }

        val result = try {
            require(method == "api") { "Use the api method" }
            require(!arg.isNullOrBlank() && arg.length <= MAX_ENCODED_REQUEST) { "Missing or oversized API request" }
            val request = Json.decodeFromString<DebugRequest>(Base64.decode(arg, Base64.NO_WRAP).decodeToString())
            buildJsonObject {
                put("ok", true)
                put("result", DebugApi.execute(request))
            }
        } catch (error: IllegalArgumentException) {
            failure("invalid_request", error.message ?: "Invalid request")
        } catch (error: Exception) {
            Log.e(TAG, "Debug API operation failed", error)
            failure("operation_failed", error.message ?: "See GuiseDebug logcat")
        }

        return Bundle().apply {
            putString("json", Base64.encodeToString(result.toString().encodeToByteArray(), Base64.NO_WRAP))
        }
    }

    private fun failure(code: String, message: String): JsonElement = buildJsonObject {
        put("ok", false)
        put("code", code)
        put("message", message)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
        throw UnsupportedOperationException()

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    private companion object {
        const val TAG = "GuiseDebug"
        const val ROOT_UID = 0
        const val SHELL_UID = 2000
        const val MAX_ENCODED_REQUEST = 22_000
    }
}
