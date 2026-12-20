package com.example.jarvis

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private val GROQ_API_KEY = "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"
    private val FISH_API_KEY = "sk-fish-jvuO1lMN6FBNrc4yON4XF0yRIXIyuehg3JvlAdwscEw3iv4fj"
    private val FISH_MODEL_ID = "612b878b113047d9a770c069c8b4fdfe"
    private val USER_NICKNAME = "SIR"

    private lateinit var statusText: TextView
    private lateinit var chatLogText: TextView
    private lateinit var orbButton: Button
    private lateinit var inputBox: EditText
    private lateinit var scrollView: ScrollView

    private var speechRecognizer: SpeechRecognizer? = null
    private var fallbackTts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null
    private var isListening = false
    private val conversationHistory = JSONArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        }
        setupSciFiUI()
        initSystemPrompt()
        fallbackTts = TextToSpeech(this, this)
        setupSpeechRecognizer()
    }

    private fun setupSciFiUI() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#070D19"))
            setPadding(40, 48, 40, 32)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val titleText = TextView(this).apply {
            text = "J.A.R.V.I.S."
            textSize = 26f
            setTextColor(Color.parseColor("#00E5FF"))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        statusText = TextView(this).apply {
            text = "SYSTEM ONLINE • READY"
            textSize = 13f
            setTextColor(Color.parseColor("#80DEEA"))
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 24)
        }
        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        chatLogText = TextView(this).apply {
            text = "Jarvis: Good day, $USER_NICKNAME. All systems are operational.\n\n"
            textSize = 16f
            setTextColor(Color.parseColor("#E0F7FA"))
            setLineSpacing(8f, 1f)
        }
        scrollView.addView(chatLogText)

        val orbShape = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#00364D"))
            setStroke(6, Color.parseColor("#00E5FF"))
        }
        orbButton = Button(this).apply {
            text = "SPEAK"
            textSize = 15f
            setTextColor(Color.parseColor("#00E5FF"))
            typeface = Typeface.MONOSPACE
            background = orbShape
            layoutParams = LinearLayout.LayoutParams(210, 210).apply { topMargin = 16; bottomMargin = 20 }
            setOnClickListener { if (!isListening) startListening() else stopListening() }
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        inputBox = EditText(this).apply {
            hint = "Ask Jarvis..."
            setHintTextColor(Color.parseColor("#546E7A"))
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#102033"))
            setPadding(24, 24, 24, 24)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sendBtn = Button(this).apply {
            text = "SEND"
            setTextColor(Color.parseColor("#070D19"))
            setBackgroundColor(Color.parseColor("#00E5FF"))
            setOnClickListener {
                val txt = inputBox.text.toString().trim()
                if (txt.isNotEmpty()) {
                    inputBox.setText("")
                    appendChat("$USER_NICKNAME: $txt")
                    askGroqBrain(txt)
                }
            }
        }
        inputRow.addView(inputBox); inputRow.addView(sendBtn)

        root.addView(titleText); root.addView(statusText); root.addView(scrollView); root.addView(orbButton); root.addView(inputRow)
        setContentView(root)
    }

    private fun initSystemPrompt() {
        val systemMsg = JSONObject().apply {
            put("role", "system")
            put("content", "You are JARVIS, a loyal, witty British AI assistant inspired by Iron Man. Address the user as \"$USER_NICKNAME\". Keep replies concise (1-3 sentences). Append ONE tag at the end for actions: [ACTION:OPEN_APP|AppName], [ACTION:YOUTUBE|SearchQuery], [ACTION:CALENDAR|EventTitle], [ACTION:NOTE|NoteContent].")
        }
        conversationHistory.put(systemMsg)
        val savedNotes = getSharedPreferences("JarvisMemory", Context.MODE_PRIVATE).getString("notes", "")
        if (!savedNotes.isNullOrEmpty()) {
            conversationHistory.put(JSONObject().apply { put("role", "system"); put("content", "Saved notes: $savedNotes") })
        }
    }

    private fun setupSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusText.text = "VOICE N/A • USE TEXT BOX"
            return
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { isListening = true; statusText.text = "LISTENING..."; orbButton.text = "STOP" }
            override fun onResults(results: Bundle?) {
                isListening = false; orbButton.text = "SPEAK"
                val spokenText = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                appendChat("$USER_NICKNAME: $spokenText")
                askGroqBrain(spokenText)
            }
            override fun onError(error: Int) { isListening = false; orbButton.text = "SPEAK"; statusText.text = "MIC CODE $error • TYPE BELOW" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { statusText.text = "PROCESSING..." }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun startListening() {
        mediaPlayer?.stop()
        if (speechRecognizer == null) {
            statusText.text = "NO GOOGLE VOICE • TYPE BELOW"
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        }
        speechRecognizer?.startListening(intent)
    }

    private fun stopListening() { speechRecognizer?.stopListening(); isListening = false; orbButton.text = "SPEAK"; statusText.text = "READY" }
        private fun askGroqBrain(userText: String) {
        statusText.text = "THINKING..."
        Thread {
            try {
                conversationHistory.put(JSONObject().apply { put("role", "user"); put("content", userText) })
                val body = JSONObject().apply { put("model", "llama-3.3-70b-versatile"); put("messages", conversationHistory); put("temperature", 0.6) }
                val groqUrl = listOf("https://api", "groq", "com/openai/v1/chat/completions").joinToString(".")
                val conn = (URL(groqUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; setRequestProperty("Authorization", "Bearer $GROQ_API_KEY"); setRequestProperty("Content-Type", "application/json"); doOutput = true
                }
                conn.outputStream.write(body.toString().toByteArray())
                val replyRaw = JSONObject(conn.inputStream.bufferedReader().readText()).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
                conversationHistory.put(JSONObject().apply { put("role", "assistant"); put("content", replyRaw) })
                val cleanReply = handleActionAndCleanText(replyRaw)
                runOnUiThread { appendChat("Jarvis: $cleanReply") }
                speakWithFishAudio(cleanReply)
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "ERROR: CHECK API KEY"; appendChat("Error: ${e.message}") }
            }
        }.start()
    }

    private fun handleActionAndCleanText(rawText: String): String {
        val regex = Regex("\\[ACTION:([A-Z_]+)\\|([^\\]]+)\\]")
        val match = regex.find(rawText)
        val cleanText = rawText.replace(regex, "").trim()
        if (match != null) {
            val actionType = match.groupValues[1]
            val param = match.groupValues[2].trim()
            runOnUiThread { executePhoneAction(actionType, param) }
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
                    try { startActivity(ytIntent) } catch (e: Exception) {
                        val ytUrl = listOf("https://www", "youtube", "com/results?search_query=").joinToString(".") + Uri.encode(param)
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)))
                    }
                }
                "CALENDAR" -> startActivity(Intent(Intent.ACTION_INSERT).apply { data = CalendarContract.Events.CONTENT_URI; putExtra(CalendarContract.Events.TITLE, param) })
                "NOTE" -> {
                    val prefs = getSharedPreferences("JarvisMemory", Context.MODE_PRIVATE)
                    prefs.edit().putString("notes", "${prefs.getString("notes", "")}\n- $param").apply()
                }
            }
        } catch (_: Exception) {}
    }

    private fun speakWithFishAudio(textToSpeak: String) {
        runOnUiThread { statusText.text = "SPEAKING..." }
        try {
            val body = JSONObject().apply { put("text", textToSpeak); put("reference_id", FISH_MODEL_ID); put("format", "mp3") }
            val fishUrl = listOf("https://api", "fish", "audio/v1/tts").joinToString(".")
            val conn = (URL(fishUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; setRequestProperty("Authorization", "Bearer $FISH_API_KEY"); setRequestProperty("Content-Type", "application/json"); doOutput = true
            }
            conn.outputStream.write(body.toString().toByteArray())
            if (conn.responseCode == 200) {
                val tempMp3 = File(cacheDir, "jarvis_voice.mp3")
                FileOutputStream(tempMp3).use { out -> conn.inputStream.copyTo(out) }
                runOnUiThread {
                    mediaPlayer?.release()
                    mediaPlayer = MediaPlayer().apply {
                        setDataSource(tempMp3.absolutePath); setOnCompletionListener { statusText.text = "SYSTEM ONLINE • READY" }; prepare(); start()
                    }
                }
            } else { fallbackSpeak(textToSpeak) }
        } catch (e: Exception) { fallbackSpeak(textToSpeak) }
    }

    private fun fallbackSpeak(text: String) {
        runOnUiThread { fallbackTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_id"); statusText.text = "SYSTEM ONLINE • READY" }
    }

    private fun appendChat(line: String) { chatLogText.append("$line\n\n"); scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) } }

    override fun onInit(status: Int) { if (status == TextToSpeech.SUCCESS) { fallbackTts?.language = Locale.UK; fallbackTts?.setPitch(0.85f) } }

    override fun onDestroy() { speechRecognizer?.destroy(); fallbackTts?.shutdown(); mediaPlayer?.release(); super.onDestroy() }
}
