package com.seyahat.androidmanager

import android.app.*
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.*
import android.provider.Settings
import android.content.pm.PackageManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

class AgentService : Service() {
    @Volatile private var running = false
    private lateinit var base: String
    private lateinit var deviceId: String
    private val channel = "android_manager_agent"

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(7, notification("Panel bağlantısı hazırlanıyor"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        base = (intent?.getStringExtra("url")
            ?: getSharedPreferences("agent", MODE_PRIVATE).getString("url", "") ?: "").trimEnd('/')
        if (base.isBlank()) { stopSelf(); return START_NOT_STICKY }
        val prefs = getSharedPreferences("agent", MODE_PRIVATE)
        deviceId = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }
        if (!running) {
            running = true
            thread(name = "agent-loop") { loop() }
        }
        return START_STICKY
    }

    private fun loop() {
        while (running) {
            try {
                val info = deviceInfo()
                request("POST", "/api/devices/register", info)

                val heartbeat = JSONObject().apply {
                    put("model", Build.MODEL)
                    put("android_version", Build.VERSION.RELEASE)
                }
                request("POST", "/api/devices/$deviceId/heartbeat", heartbeat)

                try {
                    request("POST", "/api/devices/$deviceId/metrics", metrics())
                } catch (_: Exception) {
                    // Metrics hatası komut kuyruğunu durdurmasın.
                }
                try {
                    request("POST", "/api/devices/$deviceId/system", systemInfo())
                } catch (_: Exception) {
                    // Sistem verisi hatası komut kuyruğunu durdurmasın.
                }
                val response = request("GET", "/api/devices/$deviceId/commands/next", null)
                val command = response?.optJSONObject("command")
                if (command != null && command.has("id")) executeCommand(command)
                updateNotification("Panele bağlı · ${info.optString("model")}")
            } catch (e: Exception) {
                updateNotification("Bağlantı bekleniyor: ${e.message ?: "hata"}")
            }
            try { Thread.sleep(15000) } catch (_: Exception) {}
        }
    }

    private fun deviceInfo() = JSONObject().apply {
        put("device_id", deviceId)
        put("name", "${Build.MANUFACTURER} ${Build.MODEL}")
        put("model", Build.MODEL)
        put("manufacturer", Build.MANUFACTURER)
        put("android_version", Build.VERSION.RELEASE)
        put("android", Build.VERSION.RELEASE)
        put("platform", "Android")
    }

    private fun metrics() = JSONObject().apply {
        val bm = getSystemService(BATTERY_SERVICE) as android.os.BatteryManager
        val level = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)

        put("battery", JSONObject()
            .put("percentage", level)
            .put("status", "unknown"))

        put("wifi", JSONObject())

        put("device_info", JSONObject()
            .put("model", Build.MODEL)
            .put("manufacturer", Build.MANUFACTURER)
            .put("android_version", Build.VERSION.RELEASE))
    }

    private fun systemInfo() = JSONObject().apply {
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val stat = android.os.StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val free = stat.availableBytes
        put("storage", JSONObject().put("total", total).put("available", free).put("used", total-free))
        put("memory", JSONObject().put("total", mi.totalMem).put("available", mi.availMem)
            .put("used", mi.totalMem-mi.availMem))
        put("processor", JSONObject().put("cores", Runtime.getRuntime().availableProcessors()))
        put("display", JSONObject().put("density", resources.displayMetrics.densityDpi))
        put("manufacturer", Build.MANUFACTURER)
        put("model", Build.MODEL)
        put("android", Build.VERSION.RELEASE)
    }

    private fun request(method: String, path: String, body: JSONObject?): JSONObject? {
        val conn = (URL(base + path).openConnection() as HttpURLConnection)
        conn.requestMethod = method
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("Content-Type", "application/json")
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code $path $text")
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun executeCommand(c: JSONObject) {
        val id = c.optString("id")
        val name = c.optString("command", c.optString("name", c.optString("action")))
        var output = "Komut desteklenmiyor: $name"
        var ok = false
        try {
            when (name.lowercase()) {
                "flash_on" -> { setTorch(true); output = "Flaş açıldı"; ok = true }
                "flash_off" -> { setTorch(false); output = "Flaş kapatıldı"; ok = true }
                "volume_up", "volume_down" -> {
                    val am = getSystemService(AUDIO_SERVICE) as AudioManager
                    val dir = if (name.lowercase() == "volume_up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
                    output = "Ses seviyesi değiştirildi"; ok = true
                }
                "brightness_up", "brightness_down" -> {
                    if (!Settings.System.canWrite(this)) throw SecurityException("Ekran parlaklığı izni gerekli")
                    val cur = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 120)
                    val delta = if (name.lowercase() == "brightness_up") 25 else -25
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (cur+delta).coerceIn(10,255))
                    output = "Parlaklık değiştirildi"; ok = true
                }
                
                "apps_list" -> {
                    val apps = packageManager.getInstalledApplications(0)
                    val arr = org.json.JSONArray()
                    for (app in apps) {
                        val item = org.json.JSONObject()
                        item.put("package", app.packageName)
                        item.put("name", packageManager.getApplicationLabel(app).toString())
                        arr.put(item)
                    }
                    output = arr.toString()
                    ok = true
                }
                "device_owner_status" -> {
                    val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE)
                        as android.app.admin.DevicePolicyManager
                    output = org.json.JSONObject()
                        .put("is_device_owner", dpm.isDeviceOwnerApp(packageName))
                        .put("package", packageName)
                        .put("android_version", Build.VERSION.RELEASE)
                        .put("note", "Device Owner yetkisi ayrıca yapılandırılmalıdır")
                        .toString()
                    ok = true
                }

                "youtube_open" -> {
                    val launch = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
                        ?: throw IllegalStateException("YouTube bulunamadı")
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(launch)
                    output = "YouTube açıldı"; ok = true
                }
                "youtube_close" -> { output = "Android normal uygulamalarda başka uygulamayı zorla kapatmaya izin vermiyor"; ok = false }
                else -> {}
            }
        } catch (e: Exception) { output = e.message ?: "Komut hatası" }
        try {
            request("POST", "/api/commands/$id/result",
                JSONObject().put("status", if (ok) "completed" else "failed").put("output", output))
        } catch (_: Exception) {}
    }

    private fun setTorch(on: Boolean) {
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: throw IllegalStateException("Flaş bulunamadı")
        cm.setTorchMode(cameraId, on)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(channel, "Android Manager Agent", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
    }
    private fun notification(msg: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel) else Notification.Builder(this)
        return builder.setContentTitle("Android Manager Agent").setContentText(msg)
            .setSmallIcon(android.R.drawable.stat_sys_upload).build()
    }
    private fun updateNotification(msg: String) {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(7, notification(msg))
    }
    override fun onDestroy() { running = false; super.onDestroy() }
    override fun onBind(intent: Intent?) = null
}
