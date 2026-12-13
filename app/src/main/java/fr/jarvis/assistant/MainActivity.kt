package fr.jarvis.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private val Bg = Color(0xFF07111F)
private val Panel = Color(0xFF101F32)
private val Cyan = Color(0xFF42D9F5)
private val MainText = Color(0xFFEAF7FF)
data class ChatMessage(val role: String, val content: String)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        setContent { JarvisApp(
            speak = { tts?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply") },
            listen = { launchSpeech() }
        ) }
    }
    override fun onInit(status: Int) { if (status == TextToSpeech.SUCCESS) tts?.language = Locale.FRENCH }
    private fun launchSpeech() {
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Je vous écoute.")
        }
        try { startActivityForResult(i, 701) } catch (_: Exception) {}
    }
    @Deprecated("Compatibilité Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 701 && resultCode == RESULT_OK) {
            VoiceInput.pending = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        }
    }
    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
private object VoiceInput { var pending by mutableStateOf<String?>(null) }

@Composable
private fun JarvisApp(speak: (String) -> Unit, listen: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(context, "jarvis_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", "https://openrouter.ai/api/v1") ?: "") }
    var model by remember { mutableStateOf(prefs.getString("model", "openrouter/free") ?: "openrouter/free") }
    var apiKey by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
    var showSettings by remember { mutableStateOf(apiKey.isBlank()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val messages = remember { mutableStateListOf(ChatMessage("assistant", "Bonjour. Je suis JARVIS. Comment puis-je vous aider ?")) }
    val scope = rememberCoroutineScope()
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) listen() }
    LaunchedEffect(VoiceInput.pending) { VoiceInput.pending?.let { input = it; VoiceInput.pending = null } }

    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Cyan, onBackground = MainText, onSurface = MainText)) {
        Column(Modifier.fillMaxSize().background(Bg).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("J.A.R.V.I.S.", color = Cyan, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("ASSISTANT PERSONNEL • EN LIGNE", color = Color(0xFF8DAFC4), fontSize = 10.sp, letterSpacing = 1.5.sp)
                }
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Paramètres", tint = Cyan) }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(96.dp).background(Panel, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("◉", color = Cyan, fontSize = 34.sp)
                    Text(if (busy) "TRAITEMENT EN COURS…" else "SYSTÈME OPÉRATIONNEL", color = Cyan, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(messages) { msg ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.role == "user") Arrangement.End else Arrangement.Start) {
                        Column(Modifier.widthIn(max = 310.dp).background(if (msg.role == "user") Color(0xFF12364A) else Panel, RoundedCornerShape(15.dp)).padding(12.dp)) {
                            Text(if (msg.role == "user") "VOUS" else "JARVIS", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(msg.content, color = MainText, fontSize = 14.sp)
                            if (msg.role == "assistant") TextButton(onClick = { speak(msg.content) }) { Text("Lire la réponse", color = Cyan) }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(18.dp)).padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
                    else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Icon(Icons.Default.Mic, "Dicter", tint = Cyan) }
                BasicTextField(input, { input = it }, Modifier.weight(1f).padding(8.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = MainText, fontSize = 14.sp),
                    decorationBox = { inner -> if (input.isEmpty()) Text("Écrivez à JARVIS…", color = Color.Gray); inner() })
                IconButton(enabled = !busy && input.isNotBlank(), onClick = {
                    val q = input.trim(); input = ""; messages.add(ChatMessage("user", q)); busy = true
                    scope.launch {
                        val answer = withContext(Dispatchers.IO) { callChat(endpoint, model, apiKey, messages.toList()) }
                        messages.add(ChatMessage("assistant", answer)); busy = false
                    }
                }) { Icon(Icons.Default.Send, "Envoyer", tint = Cyan) }
            }
            Text("Connexion Internet et clé API requises • Modèles gratuits uniquement", color = Color(0xFF7893A7), fontSize = 10.sp, modifier = Modifier.padding(top = 7.dp))
        }
        if (showSettings) AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Configuration IA", color = Cyan) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedTextField(endpoint, { endpoint = it }, singleLine = true, label = { Text("Adresse API") })
                OutlinedTextField(model, { model = it }, singleLine = true, label = { Text("Modèle gratuit") })
                OutlinedTextField(apiKey, { apiKey = it }, singleLine = true, label = { Text("Clé OpenRouter") })
                Text("Clé enregistrée dans le stockage chiffré du téléphone. Ne choisissez que des modèles gratuits.", color = Color.LightGray, fontSize = 11.sp)
            } },
            confirmButton = { TextButton(onClick = {
                prefs.edit().putString("endpoint", endpoint.trim().trimEnd('/')).putString("model", model.trim()).putString("api_key", apiKey.trim()).apply()
                showSettings = false
            }) { Text("Enregistrer", color = Cyan) } },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Fermer") } }
        )
    }
}

private fun callChat(endpoint: String, model: String, apiKey: String, history: List<ChatMessage>): String {
    if (apiKey.isBlank()) return "Ouvrez les paramètres et ajoutez votre clé API OpenRouter."
    return try {
        val conn = (URL(endpoint.trimEnd('/') + "/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 60000
            setRequestProperty("Authorization", "Bearer $apiKey"); setRequestProperty("Content-Type", "application/json")
            setRequestProperty("HTTP-Referer", "https://jarvis-android.local"); setRequestProperty("X-Title", "JARVIS Android")
            doOutput = true
        }
        val arr = JSONArray()
        arr.put(JSONObject().put("role", "system").put("content", "Tu es JARVIS, un assistant personnel francophone, précis et transparent. Réponds en français."))
        history.takeLast(20).forEach { arr.put(JSONObject().put("role", it.role).put("content", it.content)) }
        val body = JSONObject().put("model", model).put("messages", arr).put("temperature", 0.7)
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val raw = (if (code in 200..299) conn.inputStream else conn.errorStream).bufferedReader().use { it.readText() }
        if (code !in 200..299) "Erreur API ($code) : ${raw.take(350)}"
        else JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    } catch (e: Exception) { "Connexion impossible : ${e.localizedMessage ?: "erreur inconnue"}" }
}
