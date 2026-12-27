package com.ewana.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {
    private val uiHandler = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ewana_prefs", MODE_PRIVATE)

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 68, 44, 64)
            setBackgroundColor(Color.parseColor("#0B1120"))
        }

        val header = TextView(this).apply {
            text = "Ewana v2 Control Hub"
            textSize = 22f
            setTextColor(Color.WHITE)
        }
        val statusBadge = TextView(this).apply {
            text = "Status: Tap Check Connection"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(24, 14, 24, 14)
            background = GradientDrawable().apply {
                cornerRadius = 20f
                setColor(Color.parseColor("#1E293B"))
            }
        }
        val urlInput = EditText(this).apply {
            hint = "Backend URL"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            setText(prefs.getString("backend_url", "https://ai-agent-ue2u.onrender.com"))
        }
        val secretInput = EditText(this).apply {
            hint = "Shared Device Secret"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            setText(prefs.getString("device_secret", ""))
        }

        val memList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 16)
        }
        val searchBox = EditText(this).apply {
            hint = "Search saved memories..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
        }

        fun savePrefs() {
            prefs.edit()
                .putString("backend_url", urlInput.text.toString().trim().trimEnd('/'))
                .putString("device_secret", secretInput.text.toString().trim())
                .apply()
        }

        fun refreshHealth() {
            savePrefs()
            val base = urlInput.text.toString().trim().trimEnd('/')
            statusBadge.text = "Checking Render backend (may wake in ~45s)..."
            Thread {
                try {
                    val req = Request.Builder().url("$base/health").get().build()
                    http.newCall(req).execute().use { resp ->
                        val body = JSONObject(resp.body?.string() ?: "{}")
                        val aiOk = body.optBoolean("ai_connected", false)
                        val dbOk = body.optBoolean("supabase_configured", false)
                        uiHandler.post {
                            statusBadge.text = "Online · AI: ${if (aiOk) "OK" else "Missing"} · Cloud DB: ${if (dbOk) "OK" else "Local"}"
                        }
                    }
                } catch (e: Exception) {
                    uiHandler.post { statusBadge.text = "Offline: ${e.message}" }
                }
            }.start()
        }

        fun loadMemories() {
            savePrefs()
            val base = urlInput.text.toString().trim().trimEnd('/')
            val sec = secretInput.text.toString().trim()
            val q = Uri.encode(searchBox.text.toString().trim())
            memList.removeAllViews()
            Thread {
                try {
                    val req = Request.Builder()
                        .url("$base/api/memories?q=$q")
                        .addHeader("X-Device-Secret", sec)
                        .get()
                        .build()
                    http.newCall(req).execute().use { resp ->
                        val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("memories")
                        uiHandler.post {
                            if (arr == null || arr.length() == 0) {
                                memList.addView(TextView(this).apply {
                                    text = "No matching memories yet."
                                    setTextColor(Color.parseColor("#94A3B8"))
                                })
                                return@post
                            }
                            for (i in 0 until arr.length()) {
                                val obj = arr.getJSONObject(i)
                                val id = obj.optString("id")
                                val row = LinearLayout(this).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    setPadding(16, 12, 16, 12)
                                    background = GradientDrawable().apply {
                                        cornerRadius = 16f
                                        setColor(Color.parseColor("#162033"))
                                    }
                                }
                                val label = TextView(this).apply {
                                    text = "[${obj.optString("category")}] ${obj.optString("content")}"
                                    setTextColor(Color.WHITE)
                                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                                }
                                val del = Button(this).apply {
                                    text = "Del"
                                    setOnClickListener {
                                        Thread {
                                            val dReq = Request.Builder()
                                                .url("$base/api/memories/$id")
                                                .addHeader("X-Device-Secret", sec)
                                                .delete()
                                                .build()
                                            runCatching { http.newCall(dReq).execute().close() }
                                            uiHandler.post { loadMemories() }
                                        }.start()
                                    }
                                }
                                row.addView(label)
                                row.addView(del)
                                memList.addView(row)
                            }
                        }
                    }
                } catch (e: Exception) {
                    uiHandler.post {
                        Toast.makeText(this, "Memory load failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        }

        val checkBtn = Button(this).apply { text = "Check Connection"; setOnClickListener { refreshHealth() } }
        val memBtn = Button(this).apply { text = "Load / Search Memories"; setOnClickListener { loadMemories() } }
        val accBtn = Button(this).apply {
            text = "Enable Optional Screen Reading"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val launchBtn = Button(this).apply {
            text = "Launch Floating Blue Orb"
            setOnClickListener {
                savePrefs()
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this@MainActivity, arrayOf(Manifest.permission.RECORD_AUDIO), 201)
                }
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    val svc = Intent(this@MainActivity, FloatingOrbService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
                    Toast.makeText(this@MainActivity, "Ewana v2 Orb Active", Toast.LENGTH_SHORT).show()
                }
            }
        }

        root.addView(header)
        root.addView(statusBadge)
        root.addView(urlInput)
        root.addView(secretInput)
        root.addView(checkBtn)
        root.addView(accBtn)
        root.addView(launchBtn)
        root.addView(searchBox)
        root.addView(memBtn)
        root.addView(memList)
        scroll.addView(root)
        setContentView(scroll)
    }
}
