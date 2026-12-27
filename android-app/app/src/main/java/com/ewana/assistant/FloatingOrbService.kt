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
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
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
import java.util.concurrent.TimeUnit

class FloatingOrbService : Service(), TextToSpeech.OnInitListener {
    private lateinit var wm: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var chatPanel: LinearLayout
    private lateinit var replyView: TextView
    private lateinit var inputBox: EditText
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var pendingScreenContext: String = ""
    private val mainHandler = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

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
                .setContentText("Voice, on-demand screen read & silent call mode")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .build()
            startForeground(101, notif)
        }
    }

    private fun buildFloatingOrbUI() {
        rootView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
        chatPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(24, 24, 24, 24)
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(Color.parseColor("#EE0F172A"))
                setStroke(2, Color.parseColor("#3B82F6"))
            }
            layoutParams = LinearLayout.LayoutParams(760, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        replyView = TextView(this).apply {
            text = "Ewana ready. Tap Mic to talk or Read Screen when needed."
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        inputBox = EditText(this).apply {
            hint = "Ask Ewana..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
        }
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sendBtn = Button(this).apply {
            text = "Send"
            setOnClickListener {
                val msg = inputBox.text.toString().trim()
                if (msg.isNotEmpty()) {
                    inputBox.setText("")
                    sendToCloudBrain(msg, pendingScreenContext)
                    pendingScreenContext = ""
                }
            }
        }
        val micBtn = Button(this).apply {
            text = "Mic"
            setOnClickListener { startVoiceInput() }
        }
        val screenBtn = Button(this).apply {
            text = "Screen"
            setOnClickListener {
                val snap = EwanaAccessibilityService.captureCurrentScreenText()
                if (snap.isEmpty()) {
                    replyView.text = "Enable Ewana in Accessibility settings to use Read Screen."
                } else {
                    pendingScreenContext = snap
                    replyView.text = "Captured current screen text (${snap.length} chars). Ask your question now."
                }
            }
        }
        btnRow.addView(sendBtn)
        btnRow.addView(micBtn)
        btnRow.addView(screenBtn)
        chatPanel.addView(replyView)
        chatPanel.addView(inputBox)
        chatPanel.addView(btnRow)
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

    private fun startVoiceInput() {
        if (CallStateHelper.isUserInCall(this)) {
            replyView.text = "In a call — mic disabled. Type silently instead."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            replyView.text = "Speech recognition unavailable on this device."
            return
        }
        mainHandler.post {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { replyView.text = "Listening..." }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { replyView.text = "Processing voice..." }
                    override fun onError(error: Int) { replyView.text = "Mic error ($error). Try again." }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        if (spoken.isNotEmpty()) {
                            inputBox.setText(spoken)
                            sendToCloudBrain(spoken, pendingScreenContext)
                            pendingScreenContext = ""
                        }
                    }
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            }
            recognizer?.startListening(intent)
        }
    }

    private fun sendToCloudBrain(message: String, screenCtx: String = "") {
        val prefs = getSharedPreferences("ewana_prefs", MODE_PRIVATE)
        val baseUrl = prefs.getString("backend_url", "https://ai-agent-ue2u.onrender.com")!!.trimEnd('/')
        val secret = prefs.getString("device_secret", "")!!
        val inCall = CallStateHelper.isUserInCall(this)
        replyView.text = if (inCall) "In Call (Silent Mode)..." else "Thinking..."
        Thread {
            try {
                val payload = JSONObject()
                    .put("message", message)
                    .put("in_call", inCall)
                    .put("screen_context", screenCtx)
                    .toString()
                val req = Request.Builder()
                    .url("$baseUrl/api/chat")
                    .addHeader("X-Device-Secret", secret)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(req).execute().use { resp ->
                    val parsed = JSONObject(resp.body?.string() ?: "{}")
                    val reply = parsed.optString("reply", "No reply.")
                    val silentOnly = inCall || parsed.optString("delivery_mode") == "SILENT_TEXT_BUBBLE"
                    mainHandler.post {
                        replyView.text = if (silentOnly) "[Silent] $reply" else reply
                        if (!silentOnly) tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "ewana_tts")
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { replyView.text = "Connection issue: ${e.message}" }
            }
        }.start()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.US
    }

    override fun onDestroy() {
        super.onDestroy()
        recognizer?.destroy()
        tts?.shutdown()
        if (::rootView.isInitialized) wm.removeView(rootView)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
