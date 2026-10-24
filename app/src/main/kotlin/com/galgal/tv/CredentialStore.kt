package com.galgal.tv

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * App password from the TV login, encrypted with a key from the Android keystore (same approach
 * as galgal's `NextcloudAccountRepository`). Bound to the server it was issued for, so pointing
 * the config at another server asks for a new login instead of sending the password there.
 */
class CredentialStore(context: Context) {
    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "nextcloud_account",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private var stored by mutableStateOf(read())

    fun forServer(serverRoot: String): Credentials? =
        stored?.takeIf { it.first == serverRoot }?.second

    fun save(serverRoot: String, credentials: Credentials) {
        prefs.edit()
            .putString("server", serverRoot)
            .putString("user", credentials.user)
            .putString("password", credentials.password)
            .apply()
        stored = serverRoot to credentials
    }

    fun clear() {
        prefs.edit().clear().apply()
        stored = null
    }

    private fun read(): Pair<String, Credentials>? {
        val server = prefs.getString("server", null) ?: return null
        val user = prefs.getString("user", null) ?: return null
        val password = prefs.getString("password", null) ?: return null
        return server to Credentials(user, password)
    }
}
