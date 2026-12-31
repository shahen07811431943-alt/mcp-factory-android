package com.example.mcpfactory.tools

import android.content.Context
import android.util.Base64
import com.example.mcpfactory.net.HttpClient
import kotlinx.serialization.json.*
import java.io.File
import java.security.MessageDigest

class HttpTools(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "sandbox").apply { mkdirs() }
    private val client = HttpClient(appContext)

    fun call(name: String, args: JsonObject): String = when (name) {
        "http_request" -> request(args)
        "http_download" -> download(args)
        "http_upload" -> upload(args)
        "http_set_cookie" -> {
            client.setCookie(
                args.requiredString("name"), args.requiredString("value"),
                args.requiredString("domain"), args["path"]?.jsonPrimitive?.content ?: "/"
            )
            """{"stored":true}"""
        }
        "http_clear_cookies" -> {
            client.clearCookies(args["domain"]?.jsonPrimitive?.content ?: "")
            """{"cleared":true}"""
        }
        "http_set_proxy" -> {
            client.setProxy(args.requiredString("proxy_url"))
            """{"configured":true}"""
        }
        "http_clear_proxy" -> {
            client.clearProxy()
            """{"cleared":true}"""
        }
        "http_get_user_agent" -> buildJsonObject { put("user_agent", client.getUserAgent()) }.toString()
        "http_set_user_agent" -> {
            client.setUserAgent(args.requiredString("value"))
            """{"updated":true}"""
        }
        else -> error("Unknown HTTP tool: $name")
    }

    private fun request(args: JsonObject): String {
        val body = when {
            args["body_base64"] != null -> Base64.decode(args.requiredString("body_base64"), Base64.DEFAULT)
            args["body"] != null -> args.requiredString("body").toByteArray(Charsets.UTF_8)
            else -> null
        }
        require((body?.size ?: 0) <= 10 * 1024 * 1024) { "Request body exceeds 10 MB" }
        val requestHeaders = args["headers"].asStringMap().toMutableMap()
        args["cookies"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
            requestHeaders["Cookie"] = it
        }
        val result = client.request(
            initialUrl = args.requiredString("url"),
            method = args["method"]?.jsonPrimitive?.content?.uppercase() ?: "GET",
            headers = requestHeaders,
            body = body,
            timeoutSeconds = args["timeout"]?.jsonPrimitive?.intOrNull ?: 30,
            followRedirects = args["follow_redirects"]?.jsonPrimitive?.booleanOrNull ?: true,
            allowPrivate = args["allow_private"]?.jsonPrimitive?.booleanOrNull ?: false,
            userAgent = args["user_agent"]?.jsonPrimitive?.contentOrNull
        )
        val textual = result.body.toString(Charsets.UTF_8)
        val isText = result.body.all { it == 9.toByte() || it == 10.toByte() || it == 13.toByte() || (it.toInt() and 0xff) >= 32 }
        return buildJsonObject {
            put("status", result.status)
            put("headers", buildJsonObject { result.headers.forEach { (k, v) -> put(k, v) } })
            put("body", if (isText) textual else "")
            if (!isText) put("body_base64", Base64.encodeToString(result.body, Base64.NO_WRAP))
            put("size", result.body.size)
            put("url", result.finalUrl)
        }.toString()
    }

    private fun download(args: JsonObject): String {
        val destination = safePath(args.requiredString("path"))
        val result = client.request(
            initialUrl = args.requiredString("url"),
            method = "GET",
            headers = args["headers"].asStringMap(),
            timeoutSeconds = args["timeout"]?.jsonPrimitive?.intOrNull ?: 120,
            maxResponseBytes = 500L * 1024L * 1024L
        )
        require(result.status in 200..299) { "Download failed with HTTP ${result.status}" }
        val expected = args["sha256"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val digest = MessageDigest.getInstance("SHA-256").digest(result.body)
            .joinToString("") { "%02x".format(it) }
        if (expected.isNotBlank()) require(digest.equals(expected, true)) { "SHA-256 mismatch; file not saved" }
        destination.parentFile?.mkdirs()
        destination.writeBytes(result.body)
        return buildJsonObject { put("path", args.requiredString("path")); put("size", result.body.size); put("sha256", digest) }.toString()
    }

    private fun upload(args: JsonObject): String {
        val file = safePath(args.requiredString("path"))
        require(file.isFile && file.length() <= 500L * 1024L * 1024L) { "File missing or exceeds 500 MB" }
        val method = args["method"]?.jsonPrimitive?.content?.uppercase() ?: "PUT"
        require(method == "PUT" || method == "POST")
        val headers = args["headers"].asStringMap().toMutableMap()
        if (headers.keys.none { it.equals("Content-Type", true) }) {
            headers["Content-Type"] = contentType(file.extension)
        }
        val result = client.request(args.requiredString("url"), method, headers, file.readBytes(), timeoutSeconds = 120)
        return buildJsonObject { put("status", result.status); put("response", result.body.toString(Charsets.UTF_8).take(65536)); put("size", file.length()) }.toString()
    }

    private fun safePath(path: String): File {
        require(path.isNotBlank() && !File(path).isAbsolute)
        val canonical = File(root, path).canonicalFile
        require(canonical.path.startsWith(root.canonicalPath + File.separator)) { "Path escapes sandbox" }
        return canonical
    }

    private fun contentType(extension: String): String = when (extension.lowercase()) {
        "json" -> "application/json"
        "txt", "log", "csv" -> "text/plain; charset=utf-8"
        "html", "htm" -> "text/html"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "pdf" -> "application/pdf"
        else -> "application/octet-stream"
    }

    private fun JsonObject.requiredString(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: error("Missing $key")

    private fun JsonElement?.asStringMap(): Map<String, String> {
        if (this == null || this is JsonNull) return emptyMap()
        val obj = this.jsonObject
        require(obj.size <= 100)
        return obj.mapValues { (_, value) ->
            value.jsonPrimitive.content.also { require(it.length <= 8192) }
        }
    }
}
