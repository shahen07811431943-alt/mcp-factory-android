package com.example.mcpfactory.tools

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AndroidTools(
    private val context: Context,
    private val registry: ToolRegistry,
    private val approval: (String, String) -> Boolean
) {
    fun sendSms(phone: String, message: String): String {
        require(phone.matches(Regex("^\\+[1-9][0-9]{7,14}$"))) { "Phone must use E.164 format" }
        require(message.length in 1..160) { "Message must contain 1-160 characters" }
        require(approval("send_sms", "Send an SMS to $phone")) { "SMS action was not approved" }
        require(ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED) { "SEND_SMS permission is not granted" }
        val manager = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
        manager.sendTextMessage(phone, null, message, null, null)
        registry.audit("platform_send_sms", "phone_suffix=" + phone.takeLast(4))
        return "SMS submitted to the Android telephony service"
    }

    fun sendNotification(title: String, body: String): String {
        require(title.length in 1..100 && body.length <= 1000)
        require(approval("send_notification", "Display a notification: $title"))
        if (Build.VERSION.SDK_INT >= 33) {
            require(ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED) { "POST_NOTIFICATIONS permission is not granted" }
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "mcp_factory_tools"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "MCP Tool Factory", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        manager.notify((System.currentTimeMillis() and 0x7fffffff).toInt(), notification)
        registry.audit("platform_notification", "title=" + title.take(80))
        return "Notification posted"
    }

    fun getDeviceInfo(): String {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val metrics = context.resources.displayMetrics
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        val network = when {
            capabilities == null -> "none"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
        return buildJsonObject {
            put("model", Build.MODEL)
            put("manufacturer", Build.MANUFACTURER)
            put("android_version", Build.VERSION.RELEASE)
            put("sdk_int", Build.VERSION.SDK_INT)
            put("screen_size", "${metrics.widthPixels}x${metrics.heightPixels}")
            put("battery_level", batteryPercent)
            put("network_type", network)
        }.toString()
    }

    fun listInstalledApps(): String {
        val packages = context.packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
            .map { it.packageName }
            .sorted()
        registry.audit("platform_list_apps", "count=" + packages.size)
        return kotlinx.serialization.json.Json.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.serializer<String>()),
            packages
        )
    }

    fun readClipboard(): String {
        require(context is android.app.Activity && !context.isFinishing && !context.isDestroyed) {
            "Clipboard read requires a foreground Activity"
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = if (clipboard.hasPrimaryClip() && clipboard.primaryClip!!.itemCount > 0)
            clipboard.primaryClip!!.getItemAt(0).coerceToText(context)?.toString().orEmpty() else ""
        registry.audit("platform_clipboard_read", "characters=" + text.length)
        return text
    }

    fun writeClipboard(text: String): String {
        require(text.length <= 100_000)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("MCP Tool Factory", text))
        registry.audit("platform_clipboard_write", "characters=" + text.length)
        return "Clipboard updated"
    }

    fun vibrate(milliseconds: Long): String {
        require(milliseconds in 1..5000)
        require(approval("vibrate", "Vibrate for $milliseconds milliseconds"))
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createOneShot(milliseconds, VibrationEffect.DEFAULT_AMPLITUDE))
        else @Suppress("DEPRECATION") vibrator.vibrate(milliseconds)
        registry.audit("platform_vibrate", "duration_ms=$milliseconds")
        return "Vibration requested"
    }
}
