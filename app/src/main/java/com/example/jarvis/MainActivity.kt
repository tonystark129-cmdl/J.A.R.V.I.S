package com.example.jarvis

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.provider.CalendarContract
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var statusText: TextView
    private lateinit var sysInfoText: TextView
    private lateinit var chatLogText: TextView
    private lateinit var actionBtn: Button
    private lateinit var scrollView: ScrollView
    private lateinit var hudView: JarvisHudView

    private var mediaRecorder: MediaRecorder? = null
    private var mediaPlayer: MediaPlayer? = null
    private var fallbackTts: TextToSpeech? = null
    private var audioFile: File? = null
    private var isRecording = false

    private val conversationHistory = JSONArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        }
        fallbackTts = TextToSpeech(this, this)
        setupHudInterface()
        initSystemPrompt()
    }

    private fun getPref(key: String, def: String): String =
        getSharedPreferences("JarvisConfig", Context.MODE_PRIVATE).getString(key, def) ?: def

    private fun setupHudInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#040914"))
            setPadding(36, 40, 36, 32)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleText = TextView(this).apply {
            text = "J.A.R.V.I.S. // MARK VII"
            textSize = 20f
            setTextColor(Color.parseColor("#00E5FF"))
            typeface = Typeface.MONOSPACE
        }
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val bat = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        sysInfoText = TextView(this).apply {
            text = "PWR: $bat%  •  TIME: $timeStr  •  NET: ONLINE"
            textSize = 11f
            setTextColor(Color.parseColor("#4DD0E1"))
            typeface = Typeface.MONOSPACE
        }
        titleCol.addView(titleText)
        titleCol.addView(sysInfoText)

        val settingsBtn = Button(this).apply {
            text = "⚙"
            textSize = 20f
            setTextColor(Color.parseColor("#00E5FF"))
            setBackgroundColor(Color.parseColor("#0A192F"))
            setOnClickListener { showSettingsDialog() }
        }
        topBar.addView(titleCol)
        topBar.addView(settingsBtn)

        val hudContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 460).apply {
                topMargin = 16
                bottomMargin = 8
            }
        }
        hudView = JarvisHudView(this)
        statusText = TextView(this).apply {
            text = "STANDBY"
            textSize = 14f
            setTextColor(Color.parseColor("#E0F7FA"))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        hudContainer.addView(hudView)
        hudContainer.addView(statusText)

        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(Color.parseColor("#071122"))
            setPadding(24, 16, 24, 16)
        }
        val nick = getPref("nickname", "SIR")
        chatLogText = TextView(this).apply {
            text = "JARVIS: At your service, $nick. Tap ⚙ to enter your API keys, then tap INITIATE VOICE.\n\n"
            textSize = 14f
            setTextColor(Color.parseColor("#B2EBF2"))
            typeface = Typeface.MONOSPACE
            setLineSpacing(6f, 1f)
        }
        scrollView.addView(chatLogText)

        actionBtn = Button(this).apply {
            text = "●  INITIATE VOICE"
            textSize = 15f
            setTextColor(Color.parseColor("#040914"))
            setBackgroundColor(Color.parseColor("#00E5FF"))
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 130).apply {
                topMargin = 20
            }
            setOnClickListener {
                if (!isRecording) startWhisperRecording() else stopAndProcessWhisper()
            }
        }

        root.addView(topBar)
        root.addView(hudContainer)
        root.addView(scrollView)
        root.addView(actionBtn)
        setContentView(root)
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val groqInput = EditText(this).apply {
            hint = "Groq API Key (gsk_...)"
            setText(getPref("groq_key", ""))
        }
        val fishInput = EditText(this).apply {
            hint = "Fish Audio Key (sk-fish-...)"
            setText(getPref("fish_key", "sk-fish-jvuO1lMN6FBNrc4yON4XF0yRIXIyuehg3JvlAdwscEw3iv4fj"))
        }
        val modelInput = EditText(this).apply {
            hint = "Jarvis Model ID"
            setText(getPref("model_id", ""))
        }
        val nickInput = EditText(this).apply {
            hint = "Nickname (e.g. SIR)"
            setText(getPref("nickname", "SIR"))
        }

        layout.addView(groqInput)
        layout.addView(fishInput)
        layout.addView(modelInput)
        layout.addView(nickInput)

        AlertDialog.Builder(this)
            .setTitle("J.A.R.V.I.S. CONFIGURATION")
            .setView(layout)
            .setPositiveButton("SAVE") { _, _ ->
                getSharedPreferences("JarvisConfig", Context.MODE_PRIVATE).edit()
                    .putString("groq_key", groqInput.text.toString().trim())
                    .putString("fish_key", fishInput.text.toString().trim())
                    .putString("model_id", modelInput.text.toString().trim())
                    .putString("nickname", nickInput.text.toString().trim().ifEmpty { "SIR" })
                    .apply()
                initSystemPrompt()
                appendChat("SYSTEM: Configuration saved.")
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun initSystemPrompt() {
        while (conversationHistory.length() > 0) conversationHistory.remove(0)
        val nick = getPref("nickname", "SIR")
        val prompt = "You are JARVIS, a loyal, witty, ultra-competent British AI assistant inspired by Iron Man. Always address the user as \"$nick\". Keep replies concise, crisp, and natural for voice output (1-3 sentences max). Append ONE exact command tag at the very end when performing actions: [ACTION:OPEN_APP|AppName], [ACTION:YOUTUBE|SearchQuery], [ACTION:CALENDAR|EventTitle], [ACTION:NOTE|NoteContent]."
        conversationHistory.put(JSONObject().apply { put("role", "system"); put("content", prompt) })

        val savedNotes = getSharedPreferences("JarvisConfig", Context.MODE_PRIVATE).getString("notes", "")
        if (!savedNotes.isNullOrEmpty()) {
            conversationHistory.put(JSONObject().apply { put("role", "system"); put("content", "Saved user notes: $savedNotes") })
        }
    }
        private fun startWhisperRecording() {
        val groqKey = getPref("groq_key", "")
        if (groqKey.isEmpty()) {
            appendChat("SYSTEM: Please tap ⚙ at top-right and enter your Groq API Key first.")
            showSettingsDialog()
            return
        }
        try {
            mediaPlayer?.stop()
            audioFile = File(cacheDir, "voice_cmd.m4a")
            mediaRecorder = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16000)
                setOutputFile(audioFile!!.absolutePath)
                prepare()
                start()
            }
            isRecording = true
            hudView.setMode(2)
            statusText.text = "LISTENING..."
            actionBtn.text = "■  SEND VOICE"
            actionBtn.setBackgroundColor(Color.parseColor("#FF5252"))
        } catch (e: Exception) {
            appendChat("MIC ERROR: ${e.message}")
        }
    }

    private fun stopAndProcessWhisper() {
        try {
            mediaRecorder?.stop()
            mediaRecorder?.release()
            mediaRecorder = null
        } catch (_: Exception) {}
        isRecording = false
        hudView.setMode(1)
        statusText.text = "DECODING..."
        actionBtn.text = "●  INITIATE VOICE"
        actionBtn.setBackgroundColor(Color.parseColor("#00E5FF"))

        val file = audioFile ?: return
        Thread {
            try {
                val boundary = "JarvisBoundary" + System.currentTimeMillis()
                val whisperUrl = listOf("https://api", "groq", "com/openai/v1/audio/transcriptions").joinToString(".")
                val conn = (URL(whisperUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Authorization", "Bearer ${getPref("groq_key", "")}")
                    setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                    doOutput = true
                }
                DataOutputStream(conn.outputStream).use { out ->
                    out.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\nwhisper-large-v3\r\n")
                    out.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.m4a\"\r\nContent-Type: audio/mp4\r\n\r\n")
                    FileInputStream(file).use { it.copyTo(out) }
                    out.writeBytes("\r\n--$boundary--\r\n")
                }
                val resp = conn.inputStream.bufferedReader().readText()
                val transcript = JSONObject(resp).getString("text").trim()
                val nick = getPref("nickname", "SIR")
                runOnUiThread { appendChat("$nick: $transcript") }
                askGroqBrain(transcript)
            } catch (e: Exception) {
                runOnUiThread {
                    hudView.setMode(0); statusText.text = "STANDBY"
                    appendChat("WHISPER ERROR: ${e.message}")
                }
            }
        }.start()
    }

    private fun askGroqBrain(userText: String) {
        runOnUiThread { statusText.text = "ANALYZING..." }
        try {
            conversationHistory.put(JSONObject().apply { put("role", "user"); put("content", userText) })
            val body = JSONObject().apply { put("model", "llama-3.3-70b-versatile"); put("messages", conversationHistory); put("temperature", 0.6) }
            val chatUrl = listOf("https://api", "groq", "com/openai/v1/chat/completions").joinToString(".")
            val conn = (URL(chatUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; setRequestProperty("Authorization", "Bearer ${getPref("groq_key", "")}"); setRequestProperty("Content-Type", "application/json"); doOutput = true
            }
            conn.outputStream.write(body.toString().toByteArray())
            val replyRaw = JSONObject(conn.inputStream.bufferedReader().readText()).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            conversationHistory.put(JSONObject().apply { put("role", "assistant"); put("content", replyRaw) })
            val cleanReply = handleActionAndCleanText(replyRaw)
            runOnUiThread { appendChat("JARVIS: $cleanReply") }
            speakWithFishAudio(cleanReply)
        } catch (e: Exception) {
            runOnUiThread { hudView.setMode(0); statusText.text = "ERROR"; appendChat("BRAIN ERROR: ${e.message}") }
        }
    }

    private fun handleActionAndCleanText(rawText: String): String {
        val regex = Regex("\\[ACTION:([A-Z_]+)\\|([^\\]]+)\\]")
        val match = regex.find(rawText)
        val cleanText = rawText.replace(regex, "").trim()
        if (match != null) {
            val type = match.groupValues[1]
            val param = match.groupValues[2].trim()
            runOnUiThread { executePhoneAction(type, param) }
        }
        return cleanText
    }

    private fun executePhoneAction(type: String, param: String) {
        try {
            when (type) {
                "OPEN_APP" -> {
                    val target = packageManager.getInstalledApplications(PackageManager.GET_META_DATA).find { packageManager.getApplicationLabel(it).toString().contains(param, ignoreCase = true) }
                    if (target != null) packageManager.getLaunchIntentForPackage(target.packageName)?.let { startActivity(it) }
                }
                "YOUTUBE" -> {
                    val ytIntent = Intent(Intent.ACTION_SEARCH).apply { setPackage("com.google.android.youtube"); putExtra("query", param); flags = Intent.FLAG_ACTIVITY_NEW_TASK }
                    try { startActivity(ytIntent) } catch (_: Exception) {
                        val ytUrl = listOf("https://www", "youtube", "com/results?search_query=").joinToString(".") + Uri.encode(param)
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)))
                    }
                }
                "CALENDAR" -> startActivity(Intent(Intent.ACTION_INSERT).apply { data = CalendarContract.Events.CONTENT_URI; putExtra(CalendarContract.Events.TITLE, param) })
            }
        } catch (_: Exception) {}
    }

    private fun speakWithFishAudio(textToSpeak: String) {
        runOnUiThread { statusText.text = "VOCALIZING..." }
        val fishKey = getPref("fish_key", "")
        val modelId = getPref("model_id", "")
        if (fishKey.isEmpty() || modelId.isEmpty()) {
            runOnUiThread { hudView.setMode(0); statusText.text = "STANDBY" }
            return
        }
        try {
            val body = JSONObject().apply { put("text", textToSpeak); put("reference_id", modelId); put("format", "mp3") }
            val fishUrl = listOf("https://api", "fish", "audio/v1/tts").joinToString(".")
            val conn = (URL(fishUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; setRequestProperty("Authorization", "Bearer $fishKey"); setRequestProperty("Content-Type", "application/json"); doOutput = true
            }
            conn.outputStream.write(body.toString().toByteArray())
            if (conn.responseCode == 200) {
                val tempMp3 = File(cacheDir, "jarvis_voice.mp3")
                FileOutputStream(tempMp3).use { out -> conn.inputStream.copyTo(out) }
                runOnUiThread {
                    mediaPlayer?.release()
                    mediaPlayer = MediaPlayer().apply {
                        setDataSource(tempMp3.absolutePath)
                        setOnCompletionListener { hudView.setMode(0); statusText.text = "STANDBY" }
                        prepare(); start()
                    }
                }
            } else {
                runOnUiThread { hudView.setMode(0); statusText.text = "STANDBY" }
            }
        } catch (_: Exception) {
            runOnUiThread { hudView.setMode(0); statusText.text = "STANDBY" }
        }
    }

    private fun appendChat(line: String) {
        chatLogText.append("$line\n\n")
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onDestroy() {
        mediaRecorder?.release(); mediaPlayer?.release(); super.onDestroy()
    }

    inner class JarvisHudView(context: Context) : View(context) {
        private var angle = 0f
        private var mode = 0 // 0=Standby, 1=Thinking, 2=Listening
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        init {
            ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 6000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
                addUpdateListener { angle = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        fun setMode(m: Int) { mode = m; invalidate() }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f; val cy = height / 2f
            val baseColor = when (mode) {
                2 -> Color.parseColor("#FF5252")
                1 -> Color.parseColor("#FFD740")
                else -> Color.parseColor("#00E5FF")
            }
            paint.color = baseColor; paint.strokeWidth = 6f
            canvas.drawArc(RectF(cx - 170, cy - 170, cx + 170, cy + 170), angle, 110f, false, paint)
            canvas.drawArc(RectF(cx - 170, cy - 170, cx + 170, cy + 170), angle + 180f, 110f, false, paint)

            paint.strokeWidth = 10f; paint.alpha = 180
            canvas.drawArc(RectF(cx - 130, cy - 130, cx + 130, cy + 130), -angle * 1.5f, 240f, false, paint)

            paint.strokeWidth = 3f; paint.alpha = 100
          
