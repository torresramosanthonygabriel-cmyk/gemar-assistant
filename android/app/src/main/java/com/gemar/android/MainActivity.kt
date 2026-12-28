package com.gemar.android

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var actions: GemarActions
    private val offlineAssistant by lazy { GemarOfflineAssistant(this) }
    private var recognizer: SpeechRecognizer? = null
    private var localTts: TextToSpeech? = null

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actions = GemarActions(this)
        getSharedPreferences("gemar_secure_auth", MODE_PRIVATE).edit().clear().apply()
        requestPermissions.launch(arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.POST_NOTIFICATIONS
        ))

        setContent {
            var inCall by remember { mutableStateOf(false) }
            var modelReady by remember { mutableStateOf(false) }
            var voiceReady by remember { mutableStateOf(false) }
            var isProcessing by remember { mutableStateOf(false) }
            var status by remember { mutableStateOf("Preparando IA local...") }
            var reply by remember {
                mutableStateOf("Gemar funciona en este dispositivo; tus conversaciones no salen de aquí.")
            }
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

            DisposableEffect(Unit) {
                localTts = createLocalVoice { voiceReady = it }
                onDispose {
                    recognizer?.destroy()
                    recognizer = null
                    localTts?.stop()
                    localTts?.shutdown()
                    localTts = null
                }
            }

            LaunchedEffect(Unit) {
                try {
                    val loaded = withContext(Dispatchers.IO) { offlineAssistant.load() }
                    modelReady = loaded
                    status = if (loaded) "Listo • IA local" else "No se pudo cargar la IA local"
                    if (!loaded) reply = "No se pudo iniciar el modelo local incluido en la app."
                } catch (error: Exception) {
                    status = "IA local no disponible"
                    reply = error.message ?: "No se pudo iniciar el modelo local."
                }
            }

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
                        if (inCall) "ESCUCHANDO • $status" else status,
                        color = Color(0xFFB7E9FF),
                        fontSize = 13.sp
                    )
                }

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
                            status = "Escuchando sin conexión..."
                            listenOnce(
                                onText = { spoken ->
                                    inCall = false
                                    runCommand(spoken) { result, confirm, actions ->
                                        reply = result
                                        status = if (confirm) "Confirmación requerida"
                                        else "Listo • IA local"
                                        speakLocally(result, voiceReady)
                                        if (confirm) pending = actions else executeActions(actions)
                                        isProcessing = false
                                    }
                                    isProcessing = true
                                },
                                onError = { message ->
                                    inCall = false
                                    status = "Listo • IA local"
                                    reply = message
                                }
                            )
                        },
                        enabled = modelReady && !isProcessing,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0288D1)),
                        modifier = Modifier.size(138.dp)
                    ) {
                        Text(
                            if (inCall) "ESCUCHANDO" else "HABLAR\nCON GEMAR",
                            color = Color.White,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0x660B2A58)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(reply, color = Color.White, fontSize = 15.sp,
                            modifier = Modifier.padding(16.dp))
                    }

                    if (!voiceReady) {
                        Text(
                            "No hay una voz española sin conexión instalada; puedes leer las respuestas.",
                            color = Color(0xFFB7E9FF),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    OutlinedTextField(
                        value = typedCommand,
                        onValueChange = { typedCommand = it },
                        label = { Text("Escribe una orden") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = modelReady && !isProcessing
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = {
                            val command = typedCommand.trim()
                            if (command.isNotEmpty()) {
                                typedCommand = ""
                                isProcessing = true
                                runCommand(command) { result, confirm, actions ->
                                    reply = result
                                    status = if (confirm) "Confirmación requerida"
                                    else "Listo • IA local"
                                    speakLocally(result, voiceReady)
                                    if (confirm) pending = actions else executeActions(actions)
                                    isProcessing = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = modelReady && !isProcessing
                    ) { Text(if (isProcessing) "Procesando localmente..." else "Enviar a Gemar") }

                    pending?.let { arr ->
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = {
                                executeActions(arr)
                                pending = null
                                status = "Acción ejecutada"
                            }) { Text("Confirmar") }
                            OutlinedButton(onClick = {
                                pending = null
                                status = "Acción cancelada"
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
                }
            }
        }
    }

    private fun createLocalVoice(onReady: (Boolean) -> Unit): TextToSpeech {
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(this) { result ->
            val spanishVoice = if (result == TextToSpeech.SUCCESS) {
                engine.voices
                    ?.filter { it.locale.language == "es" && !it.isNetworkConnectionRequired }
                    ?.maxByOrNull { it.quality }
            } else {
                null
            }
            if (spanishVoice != null) {
                engine.voice = spanishVoice
                engine.setLanguage(spanishVoice.locale)
                engine.setPitch(0.82f)
                engine.setSpeechRate(0.9f)
            }
            onReady(spanishVoice != null)
        }
        return engine
    }

    private fun speakLocally(text: String, voiceReady: Boolean) {
        if (voiceReady) {
            localTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "gemar-response")
        }
    }

    private fun listenOnce(onText: (String) -> Unit, onFailure: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            onFailure("Este teléfono no ofrece reconocimiento de voz sin conexión. Escribe la orden.")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) onText(text)
                    else onFailure("No se reconoció ninguna orden.")
                }
                override fun onError(error: Int) {
                    onFailure("No se pudo reconocer la voz sin conexión. Escribe la orden.")
                }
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
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("es", "ES").toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        recognizer?.startListening(intent)
    }

    private fun runCommand(
        text: String,
        callback: (String, Boolean, JSONArray) -> Unit
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = offlineAssistant.respond(text, GemarBridge.dumpScreenTexts())
                withContext(Dispatchers.Main) {
                    callback(response.speech, response.requiresConfirmation, response.actions)
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    callback(
                        error.message ?: "La IA local no pudo responder. Intenta de nuevo.",
                        false,
                        JSONArray()
                    )
                }
            }
        }
    }
    private fun executeActions(actions: JSONArray) {
        for (i in 0 until actions.length()) {
            val obj = actions.getJSONObject(i)
            val params = obj.optJSONObject("params") ?: org.json.JSONObject()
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

}
