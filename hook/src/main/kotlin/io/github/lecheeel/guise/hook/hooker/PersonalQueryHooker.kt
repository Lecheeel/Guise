package io.github.lecheeel.guise.hook.hooker

import android.content.ContentProviderClient
import android.content.ContentResolver
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.ContactsContract
import android.provider.MediaStore
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime

internal class PersonalQueryHooker(private val runtime: HookRuntime, private val profile: HookProfiles) {
    fun install() {
        // The public overloads forward to this signature on both classes.
        listOf(ContentResolver::class.java, ContentProviderClient::class.java).forEach { owner ->
            val query = owner.getMethod(
                "query", Uri::class.java, Array<String>::class.java, Bundle::class.java, CancellationSignal::class.java,
            )
            runtime.around(query) { chain ->
                val uri = chain.getArg(0) as? Uri
                val hide = uri?.scheme == ContentResolver.SCHEME_CONTENT &&
                    profile.hidesQuery(uri.encodedAuthority.orEmpty(), uri.pathSegments)
                val result = chain.proceed()
                // Let the provider enforce permissions and supply its real projection before closing the cursor.
                if (hide && result is Cursor) result.use { MatrixCursor(it.columnNames.copyOf(), 0) } else result
            }
        }
    }
}

internal fun HookProfiles.hidesQuery(authority: String, path: List<String>): Boolean {
    val user = authority.substringBefore('@', "")
    val provider = if (user.isNotEmpty() && user.all { it in '0'..'9' }) authority.substringAfter('@') else authority
    return when (provider) {
        ContactsContract.AUTHORITY -> hideContactQueries == true && path.isNotEmpty() && path[0] !in contactMetadataPaths
        MediaStore.AUTHORITY -> when (path.getOrNull(1)) {
            "images" -> hideImageQueries == true
            "video" -> hideVideoQueries == true
            "audio" -> hideAudioQueries == true
            else -> false
        }
        else -> false
    }
}

private val contactMetadataPaths = setOf("provider_status", "settings", "syncstate", "directories", "directory")
