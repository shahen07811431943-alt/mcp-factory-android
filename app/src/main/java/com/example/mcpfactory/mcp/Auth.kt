package com.example.mcpfactory.mcp
import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
class Auth(c:Context){
 private val prefs=c.getSharedPreferences("mcp_auth",0)
 val token:String=prefs.getString("token",null)?:ByteArray(32).also{SecureRandom().nextBytes(it)}.let{Base64.encodeToString(it,Base64.NO_WRAP or Base64.URL_SAFE)}.also{prefs.edit().putString("token",it).apply()}
 fun authorized(header:String?):Boolean{val s=header?.takeIf{it.startsWith("Bearer ")}?.removePrefix("Bearer ")?:return false;return MessageDigest.isEqual(token.toByteArray(),s.toByteArray())}
}
