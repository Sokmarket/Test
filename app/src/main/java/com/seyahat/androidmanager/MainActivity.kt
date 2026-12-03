package com.seyahat.androidmanager

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var url: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("agent", MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 24)
        }
        layout.addView(TextView(this).apply {
            text = "Android Manager Agent"
            textSize = 24f
        })
        layout.addView(TextView(this).apply {
            text = "Ana telefondaki V7 panel adresini girin. Örnek: http://192.168.1.10:8005"
            textSize = 14f
        })
        url = EditText(this).apply {
            hint = "http://ANA_TELEFON_IP:8005"
            setSingleLine(true)
            setText(prefs.getString("url", "http://192.168.1.10:8005"))
        }
        layout.addView(url)
        val connect = Button(this).apply { text = "Panele bağlan ve Agent'ı başlat" }
        layout.addView(connect)
        val stop = Button(this).apply { text = "Agent'ı durdur" }
        layout.addView(stop)
        status = TextView(this).apply {
            text = "Durum: Bekliyor"
            textSize = 15f
        }
        layout.addView(status)
        setContentView(layout)

        connect.setOnClickListener {
            val base = url.text.toString().trim().trimEnd('/')
            if (!base.startsWith("http://") && !base.startsWith("https://")) {
                status.text = "Durum: http:// veya https:// ile başlayan adres girin"
                return@setOnClickListener
            }
            prefs.edit().putString("url", base).apply()
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
            }
            if (!Settings.System.canWrite(this)) {
                val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:$packageName"))
                startActivity(i)
            }
            val i = Intent(this, AgentService::class.java).putExtra("url", base)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            status.text = "Durum: Agent başlatıldı. Bildirim alanını kontrol edin."
        }
        stop.setOnClickListener {
            stopService(Intent(this, AgentService::class.java))
            status.text = "Durum: Durduruldu"
        }
    }
}
