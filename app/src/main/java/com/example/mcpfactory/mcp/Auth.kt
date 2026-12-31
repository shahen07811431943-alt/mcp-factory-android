package com.example.mcpfactory.mcp

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

class Auth(context: Context) {
    private val preferences = context.getSharedPreferences("mcp_auth", Context.MODE_PRIVATE)

    var token: String = preferences.getString("token", null) ?: createToken().also {
        preferences.edit().putString("token", it).apply()
    }
        private set

    @Synchronized
    fun regenerateToken(): String {
        token = createToken()
        preferences.edit().putString("token", token).apply()
        return token
    }

    fun authorized(header: String?, urlKey: String? = null): Boolean {
        val supplied = header
            ?.takeIf { it.startsWith("Bearer ") }
            ?.removePrefix("Bearer ")
            ?: urlKey
            ?: return false
        return MessageDigest.isEqual(
            token.toByteArray(Charsets.UTF_8),
            supplied.toByteArray(Charsets.UTF_8)
        )
    }

    private fun createToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE)
    }
}
