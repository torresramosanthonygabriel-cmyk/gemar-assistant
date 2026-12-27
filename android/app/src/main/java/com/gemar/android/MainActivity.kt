package com.gemar.android

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val baseUrl = BuildConfig.GEMAR_API_BASE_URL.trimEnd('/')
    private val http = OkHttpClient()
    private lateinit var actions: GemarActions
    private var recognizer: SpeechRecognizer? = null
    private var player: MediaPlayer? = null

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    private val auth by lazy {
        val masterKey = MasterKey.Builder(this)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            this,
            "gemar_secure_auth",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actions = GemarActions(this)
        requestPermissions.launch(arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.POST_NOTIFICATIONS
        ))

        setContent {
            var token by remember { mutableStateOf(auth.getString("token", "").orEmpty()) }
            var displayName by remember { mutableStateOf(auth.getString("name", "").orEmpty()) }
            var email by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            var registerName by remember { mutableStateOf("") }
            var inCall by remember { mutableStateOf(false) }
            var status by remember { mutableStateOf("En espera") }
            var reply by remember { mutableStateOf("Inicia sesión para vincular tu cuenta.") }
            var typedCommand by remember { mutableStateOf("") }
            var pending by remember { mutableStateOf<JSONArray?>(null) }

            val pulse = rememberInfiniteTransition(label = "gemarPulse").animateFloat(
                initialValue = 0.94f,
                targetValue = 1.08f,
                animationSpec = infiniteRepeatable(
                    tween(900, easing = FastOutSlowInEasing),
                    RepeatMode.Reverse
                ),
                label = "scale"
            )

            val background = Brush.verticalGradient(
                if (inCall) listOf(
                    Color(0xFF021229),
                    Color(0xFF073B8C),
                    Color(0xFF031936)
                ) else listOf(Color(0xFF06101E), Color(0xFF0A2240))
            )

            Column(
                modifier = Modifier.fillMaxSize().background(background).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "GEMAR",
                        color = Color(0xFF4FD8FF),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (inCall) "EN LLAMADA • $status"
                        else "$status${if (displayName.isNotBlank()) " • $displayName" else ""}",
                        color = Color(0xFFB7E9FF),
                        fontSize = 13.sp
                    )
                }

                if (token.isBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0x66112E5C)),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text("Correo") },
                                singleLine = true
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Contraseña") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = registerName,
                                onValueChange = { registerName = it },
                                label = { Text("Nombre visible") },
                                singleLine = true
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    login(email, password) { newToken, name, error ->
                                        if (newToken != null) {
                                            auth.edit().putString("token", newToken)
                                                .putString("name", name.orEmpty()).apply()
                                            token = newToken
                                            displayName = name.orEmpty()
                                            reply = "Bienvenido, $displayName."
                                            status = "Conectado"
                                        } else {
                                            reply = error ?: "Error de acceso"
                                        }
                                    }
                                }) { Text("Entrar") }
                                OutlinedButton(onClick = {
                                    register(email, password, registerName.ifBlank { "Usuario" }) { error ->
                                        reply = error ?: "Cuenta creada. Ahora inicia sesión."
                                    }
                                }) { Text("Registrar") }
                            }
                        }
                    }
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .scale(if (inCall) pulse.value else 1f)
                                .border(3.dp, Color(0xFF29B6F6), CircleShape)
                                .background(Color(0x331565C0), CircleShape)
                        )
                        Button(
                            onClick = {
                                inCall = true
                                status = "Escuchando..."
                                listenOnce(
                                    onText = { spoken ->
                                        processCommand(token, spoken) { speech, confirm, actions, audio ->
                                            reply = speech
                                            status = if (confirm) "Confirmación requerida"
                                            else "En línea"
                                            playAudio(audio)
                                            if (confirm) pending = actions else executeActions(actions)
                                        }
                                    },
                                    onError = { status = "Error de voz ($it)" }
                                )
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0288D1)),
                            modifier = Modifier.size(138.dp)
                        ) {
                            Text(
                                if (inCall) "HABLAR" else "LLAMAR\nGEMAR",
                                color = Color.White,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0x660B2A58)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(reply, color = Color.White, fontSize = 15.sp,
                            modifier = Modifier.padding(16.dp))
                    }

                    if (token.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = typedCommand,
                            onValueChange = { typedCommand = it },
                            label = { Text("Escribe una orden") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(
                            onClick = {
                                val command = typedCommand.trim()
                                if (command.isNotEmpty()) {
                                    typedCommand = ""
                                    processCommand(token, command) { speech, confirm, actions, audio ->
                                        reply = speech
                                        status = if (confirm) "Confirmación requerida" else "En línea"
                                        playAudio(audio)
                                        if (confirm) pending = actions else executeActions(actions)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Enviar a Gemar") }
                    }

                    pending?.let { arr ->
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = {
                                executeActions(arr)
                                pending = null
                                status = "Ejecutado"
                            }) { Text("Confirmar") }
                            OutlinedButton(onClick = {
                                pending = null
                                status = "Cancelado"
                            }) { Text("Cancelar") }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) { Text("Accesibilidad", color = Color(0xFF81D4FA), fontSize = 11.sp) }
                        TextButton(onClick = {
                            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
                        }) { Text("Notificaciones", color = Color(0xFF81D4FA), fontSize = 11.sp) }
                        TextButton(onClick = {
                            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                Uri.parse("package:$packageName")))
                        }) { Text("Ajustes", color = Color(0xFF81D4FA), fontSize = 11.sp) }
                    }
                    if (token.isNotBlank()) {
                        TextButton(onClick = {
                            auth.edit().clear().apply()
                            token = ""
                            displayName = ""
                            inCall = false
                        }) { Text("Cerrar sesión", color = Color(0xFFFFB4A9), fontSize = 11.sp) }
                    }
                }
            }
        }
    }

    private fun register(email: String, password: String, name: String,
                         callback: (String?) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val body = JSONObject()
                    .put("email", email.trim())
                    .put("password", password)
                    .put("display_name", name.trim()).toString()
                val request = Request.Builder()
                    .url("$baseUrl/auth/register")
                    .post(body.toRequestBody("application/json".toMediaType())).build()
                val response = http.newCall(request).execute()
                val error = if (response.isSuccessful) null
                else response.body?.string().orEmpty()
                withContext(Dispatchers.Main) { callback(error) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback("Sin conexión con el servidor") }
            }
        }
    }

    private fun login(email: String, password: String,
                      callback: (String?, String?, String?) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val body = JSONObject()
                    .put("email", email.trim())
                    .put("password", password)
                    .put("device_type", "android").toString()
                val request = Request.Builder()
                    .url("$baseUrl/auth/login")
                    .post(body.toRequestBody("application/json".toMediaType())).build()
                val response = http.newCall(request).execute()
                if (!response.isSuccessful) {
                    withContext(Dispatchers.Main) {
                        callback(null, null, "Correo o contraseña incorrectos")
                    }
                    return@launch
                }
                val json = JSONObject(response.body?.string().orEmpty())
                val token = json.getString("token")
                val name = json.getJSONObject("user").optString("display_name", "Usuario")
                withContext(Dispatchers.Main) { callback(token, name, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(null, null, "Sin conexión con el servidor") }
            }
        }
    }

    private fun listenOnce(onText: (String) -> Unit, onError: (Int) -> Unit) {
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) onText(text) else onError(-1)
                }
                override fun onError(error: Int) = onError(error)
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("es", "ES"))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer?.startListening(intent)
    }

    private fun processCommand(
        token: String,
        text: String,
        callback: (String, Boolean, JSONArray, String) -> Unit
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val payload = JSONObject()
                    .put("text", text)
                    .put("device_type", "android")
                    .put("context_items", JSONArray(GemarBridge.dumpScreenTexts()))
                    .toString()
                val request = Request.Builder()
                    .url("$baseUrl/ask")
                    .addHeader("Authorization", "Bearer $token")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                val response = http.newCall(request).execute()
                if (!response.isSuccessful) {
                    withContext(Dispatchers.Main) {
                        callback("Tu sesión expiró o el servidor rechazó la petición.",
                            false, JSONArray(), "")
                    }
                    return@launch
                }
                val json = JSONObject(response.body?.string().orEmpty())
                withContext(Dispatchers.Main) {
                    callback(
                        json.optString("speech", "Entendido."),
                        json.optBoolean("requires_confirmation", false),
                        json.optJSONArray("actions") ?: JSONArray(),
                        json.optString("audio_base64", "")
                    )
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    callback("No hay conexión con Gemar.", false, JSONArray(), "")
                }
            }
        }
    }

    private fun executeActions(actions: JSONArray) {
        for (i in 0 until actions.length()) {
            val obj = actions.getJSONObject(i)
            val params = obj.optJSONObject("params") ?: JSONObject()
            when (obj.optString("type").uppercase()) {
                "OPEN_APP" -> actionsExecutor.openApp(params.optString("app_name"))
                "PLAY_MUSIC" -> actionsExecutor.playMusic(params.optString("query"))
                "CALL_CONTACT" -> actionsExecutor.makeCall(
                    params.optString("phone"), params.optString("contact_name")
                )
                "RECORD_AUDIO" -> actionsExecutor.handleRecording(params.optString("state"))
                "COMPOSE_EMAIL" -> actionsExecutor.composeEmail(
                    params.optString("to"),
                    params.optString("subject"),
                    params.optString("body")
                )
                "DRAFT_TEXT" -> actionsExecutor.draftText(params.optString("text"))
                "CLICK_TEXT" -> GemarBridge.clickByText(params.optString("text"))
                "TYPE_TEXT" -> GemarBridge.setText(params.optString("text"))
                "GLOBAL_ACTION" -> GemarBridge.globalAction(
                    when (params.optString("action").uppercase()) {
                        "HOME" -> AccessibilityService.GLOBAL_ACTION_HOME
                        "RECENTS" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                        "NOTIFICATIONS" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                        "QUICK_SETTINGS" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                        else -> AccessibilityService.GLOBAL_ACTION_BACK
                    }
                )
                "REPLY_NOTIFICATION" -> GemarBridge.notificationService?.reply(
                    params.optString("package"), params.optString("text")
                )
                "SET_BRIGHTNESS" -> setBrightness(params.optInt("value", 180))
            }
        }
    }

    private val actionsExecutor: GemarActions
        get() = actions

    private fun setBrightness(value: Int) {
        if (!Settings.System.canWrite(this)) {
            startActivity(Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        Settings.System.putInt(
            contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        Settings.System.putInt(
            contentResolver,
            Settings.System.SCREEN_BRIGHTNESS,
            value.coerceIn(0, 255)
        )
    }

    private fun playAudio(base64Audio: String) {
        if (base64Audio.isBlank()) return
        try {
            player?.stop()
            player?.release()
            val bytes = Base64.decode(base64Audio, Base64.DEFAULT)
            val file = File.createTempFile("gemar_voice", ".mp3", cacheDir)
            FileOutputStream(file).use { it.write(bytes) }
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
                setOnCompletionListener { it.release(); player = null }
            }
        } catch (_: Exception) {
            player = null
        }
    }

    override fun onDestroy() {
        recognizer?.destroy()
        player?.release()
        super.onDestroy()
    }
}
