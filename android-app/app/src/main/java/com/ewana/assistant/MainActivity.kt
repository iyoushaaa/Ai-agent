package com.ewana.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ewana_prefs", MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }
        val title = TextView(this).apply {
            text = "Ewana — Cloud & Floating Orb Setup (Week 2)"
            textSize = 20f
        }
        val urlInput = EditText(this).apply {
            hint = "Backend URL (https://your-service.onrender.com)"
            setText(prefs.getString("backend_url", "https://ai-agent-ue2u.onrender.com"))
        }
        val secretInput = EditText(this).apply {
            hint = "Shared Device Secret"
            setText(prefs.getString("device_secret", ""))
        }
        val accBtn = Button(this).apply {
            text = "Enable Optional Screen Reading"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        val launchBtn = Button(this).apply {
            text = "Launch Floating Blue Orb"
            setOnClickListener {
                prefs.edit()
                    .putString("backend_url", urlInput.text.toString().trim())
                    .putString("device_secret", secretInput.text.toString().trim())
                    .apply()
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.RECORD_AUDIO), 201)
                }
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant Overlay permission first", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    val svc = Intent(this@MainActivity, FloatingOrbService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
                    Toast.makeText(this@MainActivity, "Ewana Orb Ready", Toast.LENGTH_SHORT).show()
                }
            }
        }
        layout.addView(title)
        layout.addView(urlInput)
        layout.addView(secretInput)
        layout.addView(accBtn)
        layout.addView(launchBtn)
        setContentView(layout)
    }
}
