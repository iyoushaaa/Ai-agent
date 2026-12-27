package com.ewana.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale

class FloatingOrbService : Service(), TextToSpeech.OnInitListener {
    private lateinit var wm: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var chatPanel: LinearLayout
    private lateinit var replyView: TextView
    private lateinit var inputBox: EditText
    private var tts: TextToSpeech? = null
    private val http = OkHttpClient()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        tts = TextToSpeech(this, this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        buildFloatingOrbUI()
    }

    private fun startAsForeground() {
        val channelId = "ewana_orb_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Ewana Floating Orb", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            val notif = Notification.Builder(this, channelId)
                .setContentTitle("Ewana Assistant Active")
                .setContentText("Floating blue orb ready (auto-silent during calls)")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()
            startForeground(101, notif)
        }
    }

    private fun buildFloatingOrbUI() {
        rootView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Draggable Floating Blue Sphere
        val orb = TextView(this).apply {
            text = "E"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2563EB"))
                setStroke(4, Color.parseColor("#93C5FD"))
            }
            layoutParams = LinearLayout.LayoutParams(132, 132)
        }

        // Expandable Silent/Voice Chat Bubble
        chatPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(24, 24, 24, 24)
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(Color.parseColor("#EE0F172A"))
                setStroke(2, Color.parseColor("#3B82F6"))
            }
            layoutParams = LinearLayout.LayoutParams(720, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

        replyView = TextView(this).apply {
            text = "Ewana ready. During phone calls, I automatically switch to silent text."
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        inputBox = EditText(this).apply {
            hint = "Ask Ewana (timetable, study, notes)..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val sendBtn = Button(this).apply {
            text = "Send"
            setOnClickListener {
                val msg = inputBox.text.toString().trim()
                if (msg.isNotEmpty()) {
                    inputBox.setText("")
                    sendToCloudBrain(msg)
                }
            }
        }
        chatPanel.addView(replyView)
        chatPanel.addView(inputBox)
        chatPanel.addView(sendBtn)
        rootView.addView(orb)
        rootView.addView(chatPanel)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40; y = 260
        }

        var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f
        orb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    touchX = event.rawX; touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - touchX).toInt()
                    params.y = initY + (event.rawY - touchY).toInt()
                    wm.updateViewLayout(rootView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (kotlin.math.abs(event.rawX - touchX) < 12 && kotlin.math.abs(event.rawY - touchY) < 12) {
                        chatPanel.visibility = if (chatPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                    true
                }
                else -> false
            }
        }
        wm.addView(rootView, params)
    }

    private fun sendToCloudBrain(message: String) {
        val prefs = getSharedPreferences("ewana_prefs", MODE_PRIVATE)
        val baseUrl = prefs.getString("backend_url", "http://127.0.0.1:8000")!!.trimEnd('/')
        val secret = prefs.getString("device_secret", "dev_secret_change_me")!!
        val inCall = CallStateHelper.isUserInCall(this)

        replyView.text = if (inCall) "🔇 In Call (Silent Text Mode) · Thinking..." else "Thinking..."

        Thread {
            try {
                val json = JSONObject().put("message", message).put("in_call", inCall).toString()
                val req = Request.Builder()
                    .url("$baseUrl/api/chat")
                    .addHeader("X-Device-Secret", secret)
                    .post(json.toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string() ?: "{}"
                    val parsed = JSONObject(body)
                    val reply = parsed.optString("reply", "No reply.")
                    val silentOnly = inCall || parsed.optString("delivery_mode") == "SILENT_TEXT_BUBBLE"

                    mainHandler.post {
                        replyView.text = if (silentOnly) "🔇 $reply" else reply
                        if (!silentOnly) {
                            tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "ewana_tts")
                        }
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { replyView.text = "Offline or unreachable backend: ${e.message}" }
            }
        }.start()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.US
    }

    override fun onDestroy() {
        super.onDestroy()
        tts?.shutdown()
        if (::rootView.isInitialized) wm.removeView(rootView)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
