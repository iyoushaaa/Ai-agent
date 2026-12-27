package com.ewana.assistant

import android.content.Intent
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

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ewana_prefs", MODE_PRIVATE)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }
        val title = TextView(this).apply {
            text = "Ewana — Cloud & Floating Orb Setup"
            textSize = 20f
        }
        val urlInput = EditText(this).apply {
            hint = "Backend URL (e.g. https://your-ewana.onrender.com)"
            setText(prefs.getString("backend_url", "http://127.0.0.1:8000"))
        }
        val secretInput = EditText(this).apply {
            hint = "Shared Device Secret"
            setText(prefs.getString("device_secret", "dev_secret_change_me"))
        }
        val saveAndLaunch = Button(this).apply {
            text = "Launch Floating Blue Orb"
            setOnClickListener {
                prefs.edit()
                    .putString("backend_url", urlInput.text.toString().trim())
                    .putString("device_secret", secretInput.text.toString().trim())
                    .apply()

                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant Overlay permission to show the blue orb", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    val svc = Intent(this@MainActivity, FloatingOrbService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc)
                    else startService(svc)
                    Toast.makeText(this@MainActivity, "Ewana Blue Orb Active!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        layout.addView(title)
        layout.addView(urlInput)
        layout.addView(secretInput)
        layout.addView(saveAndLaunch)
        setContentView(layout)
    }
}
