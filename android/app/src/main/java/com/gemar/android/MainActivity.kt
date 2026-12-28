package com.gemar.android

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Calendar
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var actions: GemarActions
    private val offlineAssistant by lazy { GemarOfflineAssistant(this) }
    private var recognizer: SpeechRecognizer? = null
    private var localTts: TextToSpeech? = null
    private var flashlightOn = false

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actions = GemarActions(this)
        requestPermissions.launch(arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION
        ))

        val initialTab = intent.getStringExtra("gemar_tab") ?: "voice"

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Purple,
                    secondary = Purple,
                    background = Black,
                    surface = Surface,
                    onPrimary = Color.White,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                GemarApp(initialTab)
            }
        }
    }

    @Composable
    private fun GemarApp(initialTab: String) {
        val prefs = getSharedPreferences("gemar_settings", MODE_PRIVATE)
        var selectedTab by remember { mutableStateOf(initialTab) }
        var modelReady by remember { mutableStateOf(false) }
        var voiceReady by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf("Preparando IA local...") }
        var reply by remember { mutableStateOf("Gemar está listo para hablar contigo.") }
        var listening by remember { mutableStateOf(false) }
        var isProcessing by remember { mutableStateOf(false) }
        var ownerName by remember { mutableStateOf(prefs.getString("owner_name", "señor") ?: "señor") }
        var accentHex by remember { mutableStateOf(prefs.getString("accent", "6D28D9") ?: "6D28D9") }
        val accent = remember(accentHex) { Color(("FF$accentHex").toLong(16)) }
        var chatText by remember { mutableStateOf("") }
        val chatMessages = remember { mutableStateListOf<ChatMessage>() }
        var pending by remember { mutableStateOf<JSONArray?>(null) }

        DisposableEffect(Unit) {
            localTts = createLocalVoice { voiceReady = it }
            GemarBridge.notificationTextListener = { notification ->
                reply = "Nueva notificación: $notification"
                speakLocally(reply, localTts?.let { voiceReady } ?: false)
            }
            onDispose {
                recognizer?.destroy()
                recognizer = null
                localTts?.stop()
                localTts?.shutdown()
                localTts = null
                GemarBridge.notificationTextListener = null
            }
        }

        LaunchedEffect(Unit) {
            try {
                val loaded = withContext(Dispatchers.IO) { offlineAssistant.load() }
                modelReady = loaded
                status = if (loaded) "Listo • IA local" else "No se pudo cargar la IA local"
            } catch (error: Exception) {
                status = "IA local no disponible"
                reply = error.message ?: "No se pudo iniciar el modelo local."
            }
        }

        Scaffold(
            containerColor = Black,
            bottomBar = {
                NavigationBar(containerColor = Surface) {
                    BottomTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = selectedTab == tab.id,
                            onClick = { selectedTab = tab.id },
                            icon = {
                                Text(tab.icon, color = if (selectedTab == tab.id) accent else Muted)
                            },
                            label = {
                                Text(tab.label, color = if (selectedTab == tab.id) accent else Muted)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = accent.copy(alpha = 0.18f)
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Black)
                    .padding(padding)
                    .padding(horizontal = 18.dp)
            ) {
                when (selectedTab) {
                    "voice" -> VoiceScreen(
                        accent = accent,
                        status = status,
                        reply = reply,
                        listening = listening,
                        isProcessing = isProcessing,
                        modelReady = modelReady,
                        voiceReady = voiceReady,
                        ownerName = ownerName,
                        onMic = {
                            listening = true
                            listenOnce(
                                onText = { spoken ->
                                    listening = false
                                    isProcessing = true
                                    runCommand(spoken) { result, confirm, requestedActions ->
                                        reply = result
                                        status = if (confirm) "Confirmación requerida" else "Listo • IA local"
                                        speakLocally(result, voiceReady)
                                        pending = if (confirm) requestedActions else null
                                        if (!confirm) executeActions(requestedActions)
                                        isProcessing = false
                                    }
                                },
                                onError = { message ->
                                    listening = false
                                    reply = message
                                }
                            )
                        },
                        pending = pending,
                        onConfirm = {
                            executeActions(pending ?: JSONArray())
                            pending = null
                            status = "Acción ejecutada"
                        },
                        onCancel = {
                            pending = null
                            status = "Acción cancelada"
                        }
                    )
                    "chat" -> ChatScreen(
                        accent = accent,
                        modelReady = modelReady,
                        isProcessing = isProcessing,
                        messages = chatMessages,
                        text = chatText,
                        onTextChange = { chatText = it },
                        onSend = {
                            val command = chatText.trim()
                            if (command.isNotEmpty()) {
                                chatMessages.add(ChatMessage(command, true))
                                chatText = ""
                                isProcessing = true
                                runCommand(command) { result, confirm, requestedActions ->
                                    chatMessages.add(ChatMessage(result, false))
                                    reply = result
                                    speakLocally(result, voiceReady)
                                    pending = if (confirm) requestedActions else null
                                    if (!confirm) executeActions(requestedActions)
                                    isProcessing = false
                                }
                            }
                        }
                    )
                    "panel" -> PanelScreen(
                        accent = accent,
                        ownerName = ownerName,
                        accentHex = accentHex,
                        onOwnerName = { name ->
                            ownerName = name.ifBlank { "señor" }
                            prefs.edit().putString("owner_name", ownerName).apply()
                        },
                        onAccent = { hex ->
                            accentHex = hex
                            prefs.edit().putString("accent", hex).apply()
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun VoiceScreen(
        accent: Color,
        status: String,
        reply: String,
        listening: Boolean,
        isProcessing: Boolean,
        modelReady: Boolean,
        voiceReady: Boolean,
        ownerName: String,
        onMic: () -> Unit,
        pending: JSONArray?,
        onConfirm: () -> Unit,
        onCancel: () -> Unit
    ) {
        val greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Buenos días"
            in 12..18 -> "Buenas tardes"
            else -> "Buenas noches"
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(18.dp))
            Text("GEMAR", color = accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("$greeting, $ownerName", color = Color(0xFFDCC9FF), fontSize = 16.sp)
            Text(status, color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(28.dp))
            Card(
                modifier = Modifier.size(210.dp),
                shape = CircleShape,
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                border = BorderStroke(3.dp, accent)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(
                        onClick = onMic,
                        enabled = modelReady && !isProcessing,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        modifier = Modifier.size(150.dp)
                    ) {
                        Text(
                            if (listening) "ESCUCHANDO" else if (isProcessing) "PENSANDO" else "MICRÓFONO",
                            textAlign = TextAlign.Center,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("GEMAR DICE", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(reply, color = Color.White, fontSize = 16.sp)
                }
            }
            if (!voiceReady) {
                Text(
                    "Instala una voz española offline para escuchar las respuestas.",
                    color = Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            pending?.let {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = accent)) {
                        Text("Confirmar")
                    }
                    OutlinedButton(onClick = onCancel) { Text("Cancelar", color = accent) }
                }
            }
        }
    }

    @Composable
    private fun ChatScreen(
        accent: Color,
        modelReady: Boolean,
        isProcessing: Boolean,
        messages: List<ChatMessage>,
        text: String,
        onTextChange: (String) -> Unit,
        onSend: () -> Unit
    ) {
        Column(Modifier.fillMaxSize()) {
            Text("Conversación", color = accent, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp, bottom = 12.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                messages.forEach { message ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (message.user) Arrangement.End else Arrangement.Start
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (message.user) accent else Surface
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(0.82f).padding(vertical = 4.dp)
                        ) {
                            Text(message.text, modifier = Modifier.padding(12.dp), color = Color.White)
                        }
                    }
                }
            }
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                label = { Text("Escribe una pregunta", color = Muted) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = modelReady && !isProcessing,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Muted,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onSend,
                enabled = modelReady && !isProcessing,
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (isProcessing) "Procesando..." else "Enviar") }
            Spacer(Modifier.height(8.dp))
        }
    }

    @Composable
    private fun PanelScreen(
        accent: Color,
        ownerName: String,
        accentHex: String,
        onOwnerName: (String) -> Unit,
        onAccent: (String) -> Unit
    ) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Text("Panel", color = accent, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp, bottom = 12.dp))
            PanelCard("Personalización", accent) {
                OutlinedTextField(
                    value = ownerName,
                    onValueChange = onOwnerName,
                    label = { Text("Cómo quieres que Gemar te llame") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                Text("Color principal", color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    listOf("6D28D9", "A855F7", "2563EB", "059669", "DC2626").forEach { hex ->
                        Button(
                            onClick = { onAccent(hex) },
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(("FF$hex").toLong(16))),
                            border = if (accentHex == hex) BorderStroke(2.dp, Color.White) else null
                        ) {}
                    }
                }
            }

            PanelCard("Servicios vinculados", accent) {
                val services = listOf(
                    "GPS" to "Ubicación y rutas" ,
                    "Gmail" to "Leer y redactar correos",
                    "Calendario" to "Fechas y citas",
                    "YouTube" to "Música y videos",
                    "WhatsApp" to "Notificaciones y llamadas",
                    "Mensajes" to "Notificaciones y respuestas",
                    "Aplicaciones" to "Abrir y controlar apps"
                )
                services.forEach { (name, detail) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name, color = Color.White, fontWeight = FontWeight.Bold)
                            Text(detail, color = Muted, fontSize = 12.sp)
                        }
                        TextButton(onClick = { openService(name) }) {
                            Text("Abrir", color = accent)
                        }
                    }
                    HorizontalDivider(color = Muted.copy(alpha = 0.15f))
                }
            }

            PanelCard("Controles", accent) {
                val controls = listOf(
                    "Brillo", "Volumen", "Linterna", "Bloquear dispositivo",
                    "Accesibilidad", "Notificaciones", "Widget flotante"
                )
                controls.forEach { control ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(control, color = Color.White)
                        TextButton(onClick = { runControl(control) }) {
                            Text("Editar", color = accent)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    @Composable
    private fun PanelCard(title: String, accent: Color, content: @Composable ColumnScope.() -> Unit) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(title, color = accent, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                content()
            }
        }
    }

    private fun openService(name: String) {
        val intent = when (name) {
            "GPS" -> {
                val locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val location = if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    locationManager.getProviders(true).asSequence()
                        .mapNotNull { runCatching { locationManager.getLastKnownLocation(it) }.getOrNull() }
                        .maxByOrNull { it.time }
                } else null
                if (location != null) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(
                        "geo:${location.latitude},${location.longitude}?q=${location.latitude},${location.longitude}(Mi ubicación)"
                    ))
                } else {
                    Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=ubicación actual"))
                }
            }
            "Gmail" -> Intent(Intent.ACTION_MAIN).setPackage("com.google.android.gm")
            "Calendario" -> Intent(Intent.ACTION_MAIN).setPackage("com.google.android.calendar")
            "YouTube" -> Intent(Intent.ACTION_MAIN).setPackage("com.google.android.youtube")
            "WhatsApp" -> Intent(Intent.ACTION_MAIN).setPackage("com.whatsapp")
            "Mensajes" -> Intent(Intent.ACTION_MAIN).setPackage("com.google.android.apps.messaging")
            "Aplicaciones" -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }.onFailure {
            startActivity(Intent(Settings.ACTION_APPLICATIONS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun runControl(control: String) {
        when (control) {
            "Brillo" -> startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Volumen" -> startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Linterna" -> {
                flashlightOn = !flashlightOn
                if (!actions.setFlashlight(flashlightOn)) flashlightOn = false
            }
            "Bloquear dispositivo" -> actions.lockDevice()
            "Accesibilidad" -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Notificaciones" -> startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Widget flotante" -> {
                if (Settings.canDrawOverlays(this)) {
                    startService(Intent(this, GemarOverlayService::class.java))
                } else {
                    startActivity(Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }

    private fun createLocalVoice(onReady: (Boolean) -> Unit): TextToSpeech {
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(this) { result ->
            val spanishVoice = if (result == TextToSpeech.SUCCESS) {
                engine.voices?.filter {
                    it.locale.language == "es" && !it.isNetworkConnectionRequired
                }?.maxByOrNull { it.quality }
            } else null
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
        if (voiceReady) localTts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "gemar-response")
    }

    private fun listenOnce(onText: (String) -> Unit, onFailure: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            onFailure("Este teléfono no ofrece reconocimiento de voz sin conexión. Usa el chat.")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) onText(text) else onFailure("No se reconoció ninguna orden.")
                }
                override fun onError(error: Int) =
                    onFailure("No se pudo reconocer la voz. Usa el chat.")
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        recognizer?.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("es", "ES").toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        )
    }

    private fun runCommand(text: String, callback: (String, Boolean, JSONArray) -> Unit) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val response = offlineAssistant.respond(text, GemarBridge.dumpScreenTexts())
                withContext(Dispatchers.Main) {
                    callback(response.speech, response.requiresConfirmation, response.actions)
                }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    callback(error.message ?: "La IA local no pudo responder.", false, JSONArray())
                }
            }
        }
    }

    private fun executeActions(actionsArray: JSONArray) {
        for (i in 0 until actionsArray.length()) {
            val obj = actionsArray.getJSONObject(i)
            val params = obj.optJSONObject("params") ?: org.json.JSONObject()
            when (obj.optString("type").uppercase()) {
                "OPEN_APP" -> actions.openApp(params.optString("app_name"))
                "PLAY_MUSIC" -> actions.playMusic(params.optString("query"))
                "CALL_CONTACT" -> actions.makeCall(params.optString("phone"), params.optString("contact_name"))
                "RECORD_AUDIO" -> actions.handleRecording(params.optString("state"))
                "COMPOSE_EMAIL" -> actions.composeEmail(params.optString("to"), params.optString("subject"), params.optString("body"))
                "DRAFT_TEXT" -> actions.draftText(params.optString("text"))
                "CLICK_TEXT" -> GemarBridge.clickByText(params.optString("text"))
                "TYPE_TEXT" -> GemarBridge.setText(params.optString("text"))
                "GLOBAL_ACTION" -> GemarBridge.globalAction(
                    when (params.optString("action").uppercase()) {
                        "HOME" -> AccessibilityService.GLOBAL_ACTION_HOME
                        "RECENTS" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                        "NOTIFICATIONS" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                        "QUICK_SETTINGS" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                        "LOCK" -> if (Build.VERSION.SDK_INT >= 28)
                            AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
                        else AccessibilityService.GLOBAL_ACTION_HOME
                        else -> AccessibilityService.GLOBAL_ACTION_BACK
                    }
                )
                "REPLY_NOTIFICATION" -> GemarBridge.notificationService?.reply(
                    params.optString("package"), params.optString("text")
                )
                "SET_BRIGHTNESS" -> setBrightness(params.optInt("value", 180))
                "SET_FLASHLIGHT" -> actions.setFlashlight(params.optBoolean("enabled", true))
                "SET_VOLUME" -> actions.setVolume(params.optInt("value", 50))
                "LOCK_DEVICE" -> actions.lockDevice()
            }
        }
    }

    private fun setBrightness(value: Int) {
        if (!Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS,
            value.coerceIn(0, 255))
    }

    override fun onDestroy() {
        recognizer?.destroy()
        localTts?.shutdown()
        super.onDestroy()
    }
}

private val Purple = Color(0xFF6D28D9)
private val Black = Color(0xFF000000)
private val Surface = Color(0xFF121018)
private val Muted = Color(0xFF9C8FB3)

private data class BottomTab(val id: String, val label: String, val icon: String)
private val BottomTabs = listOf(
    BottomTab("voice", "Voz", "◉"),
    BottomTab("chat", "Chat", "◆"),
    BottomTab("panel", "Panel", "≡")
)

private data class ChatMessage(val text: String, val user: Boolean)
