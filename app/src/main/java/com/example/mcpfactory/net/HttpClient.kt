package com.example.mcpfactory.net

import android.content.Context
import okhttp3.Authenticator
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.Dns
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class HttpResponseData(
    val status: Int,
    val headers: Map<String, String>,
    val body: ByteArray,
    val finalUrl: String
)

class HttpClient(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("http_settings", Context.MODE_PRIVATE)
    private val cookieJar = PersistentCookieJar(preferences)

    fun setCookie(name: String, value: String, domain: String, path: String = "/") {
        require(name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}")))
        require(value.length <= 4096 && !value.contains('\r') && !value.contains('\n'))
        val normalized = domain.trim().removePrefix(".").lowercase()
        require(normalized.matches(Regex("[a-z0-9.-]{1,253}")) && !normalized.startsWith("-") && !normalized.endsWith("."))
        require(path.startsWith("/") && path.length <= 1024)
        val url = HttpUrl.Builder().scheme("https").host(normalized).addPathSegments(path.removePrefix("/")).build()
        val cookie = Cookie.Builder().name(name).value(value).domain(normalized).path(path).build()
        cookieJar.store(url, cookie)
    }

    fun clearCookies(domain: String = "") {
        cookieJar.clear(domain.trim().removePrefix(".").lowercase())
    }

    fun setProxy(proxyUrl: String) {
        val uri = URI(proxyUrl)
        require(uri.scheme == "http" || uri.scheme == "socks5") { "Proxy scheme must be http or socks5" }
        require(!uri.host.isNullOrBlank() && uri.port in 1..65535) { "Proxy must include host and port" }
        preferences.edit().putString("proxy_url", proxyUrl).apply()
    }

    fun clearProxy() { preferences.edit().remove("proxy_url").apply() }

    fun getUserAgent(): String =
        preferences.getString("user_agent", DEFAULT_USER_AGENT) ?: DEFAULT_USER_AGENT

    fun setUserAgent(value: String) {
        require(value.isNotBlank() && value.length <= 512 && !value.contains('\r') && !value.contains('\n'))
        preferences.edit().putString("user_agent", value).apply()
    }

    fun request(
        initialUrl: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        timeoutSeconds: Int = 30,
        followRedirects: Boolean = true,
        allowPrivate: Boolean = false,
        userAgent: String? = null,
        maxResponseBytes: Long = MAX_RESPONSE_BYTES
    ): HttpResponseData {
        require(method in METHODS) { "Unsupported HTTP method" }
        require(timeoutSeconds in 1..120) { "Timeout must be between 1 and 120 seconds" }
        require(maxResponseBytes in 1..MAX_DOWNLOAD_BYTES)
        require(headers.size <= 100)
        var target = URI(initialUrl)
        validateTarget(target, allowPrivate)
        val proxyConfigured = !preferences.getString("proxy_url", null).isNullOrBlank()
        require(!proxyConfigured || allowPrivate) {
            "Private-address protection cannot be guaranteed through a proxy; set allow_private=true only for a trusted proxy"
        }
        var currentMethod = method
        var currentBody = body
        val client = buildClient(timeoutSeconds, allowPrivate)
        for (redirect in 0..10) {
            val targetUrl = target.toString().toHttpUrlOrNullCompat()
                ?: throw IllegalArgumentException("Invalid HTTP URL")
            val builder = Request.Builder().url(targetUrl)
                .header("User-Agent", userAgent ?: getUserAgent())
            headers.forEach { (key, value) ->
                require(key.length in 1..128 && value.length <= 8192 && !value.contains('\r') && !value.contains('\n'))
                builder.header(key, value)
            }
            if (currentMethod == "HEAD") builder.head()
            else if (currentMethod in BODY_METHODS) {
                builder.method(currentMethod, (currentBody ?: ByteArray(0)).toRequestBody(
                    headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.toMediaTypeOrNull()
                ))
            } else builder.get()

            val response = client.newCall(builder.build()).execute()
            try {
                val location = response.header("Location")
                if (followRedirects && response.code in REDIRECT_CODES && location != null) {
                    require(redirect < 10) { "Too many HTTP redirects" }
                    val next = target.resolve(location)
                    validateTarget(next, allowPrivate)
                    if (response.code == 303 || ((response.code == 301 || response.code == 302) && currentMethod == "POST")) {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    target = next
                    continue
                }
                val responseBytes = readLimited(response.body?.byteStream(), maxResponseBytes)
                val responseHeaders = response.headers.names().associateWith { response.headers.values(it).joinToString(", ") }
                return HttpResponseData(response.code, responseHeaders, responseBytes, target.toString())
            } finally {
                response.close()
            }
        }
        throw IOException("Redirect processing did not complete")
    }

    private fun buildClient(timeoutSeconds: Int, allowPrivate: Boolean): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
            .callTimeout((timeoutSeconds * 2L).coerceAtMost(240L), TimeUnit.SECONDS)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    val addresses = Dns.SYSTEM.lookup(hostname)
                    if (!allowPrivate) addresses.forEach(::requirePublicAddress)
                    return addresses
                }
            })
        val rawProxy = preferences.getString("proxy_url", null)
        if (!rawProxy.isNullOrBlank()) {
            val uri = URI(rawProxy)
            val type = if (uri.scheme == "socks5") Proxy.Type.SOCKS else Proxy.Type.HTTP
            builder.proxy(Proxy(type, InetSocketAddress(uri.host, uri.port)))
            if (!uri.rawUserInfo.isNullOrBlank() && type == Proxy.Type.HTTP) {
                val credentials = uri.rawUserInfo.split(":", limit = 2)
                builder.proxyAuthenticator(Authenticator { _, response ->
                    response.request.newBuilder()
                        .header("Proxy-Authorization", Credentials.basic(
                            java.net.URLDecoder.decode(credentials[0], "UTF-8"),
                            java.net.URLDecoder.decode(credentials.getOrElse(1) { "" }, "UTF-8")
                        )).build()
                })
            }
        }
        return builder.build()
    }

    private fun validateTarget(uri: URI, allowPrivate: Boolean) {
        require(uri.scheme == "http" || uri.scheme == "https") { "Only HTTP and HTTPS URLs are allowed" }
        require(!uri.host.isNullOrBlank() && uri.userInfo == null) { "URL host is invalid or contains credentials" }
        require(uri.port == -1 || uri.port in 1..65535) { "Invalid URL port" }
        if (!allowPrivate) Dns.SYSTEM.lookup(uri.host).forEach(::requirePublicAddress)
    }

    private fun requirePublicAddress(address: InetAddress) {
        val b = address.address
        val blocked = address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress ||
            (b.size == 16 && (b[0].toInt() and 0xfe) == 0xfc) ||
            (b.size == 4 && (
                (b[0].toInt() and 0xff) == 0 ||
                (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64 ||
                (b[0].toInt() and 0xff) == 192 && (b[1].toInt() and 0xff) == 0 ||
                (b[0].toInt() and 0xff) == 198 && ((b[1].toInt() and 0xff) == 18 || (b[1].toInt() and 0xff) == 19)
            ))
        require(!blocked) { "Request blocked: private, local, or reserved IP address" }
    }

    private fun readLimited(input: java.io.InputStream?, limit: Long): ByteArray {
        if (input == null) return ByteArray(0)
        input.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                total += count
                require(total <= limit) { "HTTP response exceeds size limit ($limit bytes)" }
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        }
    }

    private class PersistentCookieJar(private val prefs: android.content.SharedPreferences) : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val editor = prefs.edit()
            cookies.forEach { cookie ->
                val key = COOKIE_PREFIX + cookie.domain
                val existing = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
                existing.removeAll { it.substringBefore(';').substringBefore('=') == cookie.name }
                existing.add("${cookie.name}=${cookie.value}; Domain=${cookie.domain}; Path=${cookie.path}")
                editor.putStringSet(key, existing)
            }
            editor.apply()
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            prefs.all.filterKeys { it.startsWith(COOKIE_PREFIX) }
                .values.flatMap { (it as? Set<*>)?.filterIsInstance<String>().orEmpty() }
                .mapNotNull { Cookie.parse(url, it) }
                .filter { it.matches(url) }

        fun store(url: HttpUrl, cookie: Cookie) {
            saveFromResponse(url, listOf(cookie))
        }

        fun clear(domain: String) {
            val editor = prefs.edit()
            if (domain.isBlank()) prefs.all.keys.filter { it.startsWith(COOKIE_PREFIX) }.forEach(editor::remove)
            else editor.remove(COOKIE_PREFIX + domain)
            editor.apply()
        }
    }

    companion object {
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        private const val COOKIE_PREFIX = "cookie."
        private const val MAX_RESPONSE_BYTES = 10L * 1024L * 1024L
        private const val MAX_DOWNLOAD_BYTES = 500L * 1024L * 1024L
        private val METHODS = setOf("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD")
        private val BODY_METHODS = setOf("POST", "PUT", "PATCH", "DELETE")
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}

private fun String.toHttpUrlOrNullCompat(): HttpUrl? =
    runCatching { this.toHttpUrlOrNull() }.getOrNull()
