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
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.provider.AlarmClock
import android.speech.tts.TextToSpeech
import android.view.HapticFeedbackConstants
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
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
    private var orbView: TextView? = null
    private var pulseX: ObjectAnimator? = null
    private var pulseY: ObjectAnimator? = null
    private fun setOrbState(state: String) {
        val view = orbView ?: return
        pulseX?.cancel(); pulseY?.cancel()
        val fill = when (state) {
            "listening" -> "#0EA5E9"
            "thinking" -> "#6366F1"
            "speaking" -> "#10B981"
            "call" -> "#475569"
            else -> "#2563EB"
        }
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(fill))
            setStroke(4, Color.parseColor("#BFDBFE"))
        }
        val peak = if (state == "listening" || state == "thinking") 1.16f else 1.06f
        val dur = if (state == "listening") 480L else 1300L
        pulseX = ObjectAnimator.ofFloat(view, "scaleX", 1f, peak).apply { duration = dur; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start() }
        pulseY = ObjectAnimator.ofFloat(view, "scaleY", 1f, peak).apply { duration = dur; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start() }
    }
    private fun runDeviceAction(action: JSONObject?) {
        if (action == null) return
        when (action.optString("type")) {
            "set_timer" -> {
                val secs = action.optInt("seconds", 60)
                val i = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, secs)
                    putExtra(AlarmClock.EXTRA_MESSAGE, action.optString("label", "Ewana Timer"))
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(i) }
            }
            "open_app" -> {
                val v = action.optString("value")
                val i = if (v.startsWith("android.")) Intent(v) else packageManager.getLaunchIntentForPackage(v)
                i?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (i != null) runCatching { startActivity(i) }
            }
        }
    }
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
        orbView = orb
        setOrbState("idle")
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
                        orb.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        if (chatPanel.visibility == View.VISIBLE) {
                            chatPanel.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(140).withEndAction { chatPanel.visibility = View.GONE }.start()
                        } else {
                            chatPanel.alpha = 0f; chatPanel.scaleX = 0.92f; chatPanel.scaleY = 0.92f; chatPanel.visibility = View.VISIBLE
                            chatPanel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(OvershootInterpolator(1.1f)).start()
                        }
                    } else {
                        val sw = resources.displayMetrics.widthPixels
                        val snapX = if (params.x + orb.width / 2 < sw / 2) 24 else sw - orb.width - 24
                        ValueAnimator.ofInt(params.x, snapX).apply {
                            duration = 200
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { anim -> params.x = anim.animatedValue as Int; runCatching { wm.updateViewLayout(rootView, params) } }
                            start()
                        }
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
            pulseX?.cancel(); pulseY?.cancel()
        recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { setOrbState("listening"); replyView.text = "Listening..." }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { replyView.text = "Processing voice..." }
                    override fun onError(error: Int) { setOrbState("idle"); replyView.text = "Mic error ($error). Try again." }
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
        setOrbState(if (inCall) "call" else "thinking")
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
                        runDeviceAction(parsed.optJSONObject("action"))
                        if (!silentOnly) { setOrbState("speaking"); tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "ewana_tts") } else setOrbState("call")
                        mainHandler.postDelayed({ setOrbState(if (CallStateHelper.isUserInCall(this@FloatingOrbService)) "call" else "idle") }, 2400)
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
        pulseX?.cancel(); pulseY?.cancel()
        recognizer?.destroy()
        tts?.shutdown()
        if (::rootView.isInitialized) wm.removeView(rootView)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
