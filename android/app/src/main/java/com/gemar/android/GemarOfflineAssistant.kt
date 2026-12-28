package com.gemar.android

import android.content.Context
import com.llamatik.core.platform.LlamaBridge
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

internal data class GemarReply(
    val speech: String,
    val requiresConfirmation: Boolean,
    val actions: JSONArray
)

internal class GemarOfflineAssistant(context: Context) {
    private val preferences = context.getSharedPreferences("gemar_offline", Context.MODE_PRIVATE)
    private var loaded = false

    @Synchronized
    fun load(): Boolean {
        if (loaded) return true

        LlamaBridge.updateGenerateParams(
            temperature = 0.2f,
            maxTokens = 256,
            topP = 0.9f,
            topK = 40,
            repeatPenalty = 1.1f,
            contextLength = 2048,
            numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
            useMmap = true
        )
        val modelPath = LlamaBridge.getModelPath(MODEL_FILE_NAME)
        if (!File(modelPath).isFile) {
            throw IllegalStateException("No se encontró el modelo local de Gemar.")
        }
        loaded = LlamaBridge.initGenerateModel(modelPath)
        return loaded
    }

    @Synchronized
    fun respond(text: String, screenContext: List<String>): GemarReply {
        check(loaded) { "La IA local todavía no está lista." }

        val history = readHistory()
        val context = buildString {
            appendLine("Conversación reciente:")
            history.forEach { item ->
                append(item.optString("role"))
                append(": ")
                appendLine(item.optString("content"))
            }
            if (screenContext.isNotEmpty()) {
                appendLine("Texto visible en pantalla:")
                appendLine(screenContext.take(35).joinToString(" | ").take(3000))
            }
        }.take(5000)

        val raw = LlamaBridge.generateWithContext(SYSTEM_PROMPT, context, text)
        val reply = parseReply(raw)
        saveTurn(text, reply.speech)
        return reply
    }

    private fun readHistory(): List<JSONObject> {
        val saved = preferences.getString(HISTORY_KEY, "[]") ?: "[]"
        val array = try {
            JSONArray(saved)
        } catch (error: JSONException) {
            throw IllegalStateException("No se pudo leer el historial local.", error)
        }
        return (0 until array.length()).map { array.getJSONObject(it) }.takeLast(6)
    }

    private fun saveTurn(userText: String, assistantText: String) {
        val history = JSONArray()
        readHistory().forEach { history.put(it) }
        history.put(JSONObject().put("role", "Usuario").put("content", userText.take(1000)))
        history.put(JSONObject().put("role", "Gemar").put("content", assistantText.take(1000)))
        val trimmed = JSONArray()
        val first = (history.length() - 12).coerceAtLeast(0)
        for (index in first until history.length()) trimmed.put(history.getJSONObject(index))
        preferences.edit().putString(HISTORY_KEY, trimmed.toString()).apply()
    }

    private fun parseReply(raw: String): GemarReply {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) {
            throw IllegalArgumentException("La IA local no devolvió una respuesta válida.")
        }

        val json = try {
            JSONObject(raw.substring(start, end + 1))
        } catch (error: JSONException) {
            throw IllegalArgumentException("La IA local no devolvió una respuesta válida.", error)
        }
        val speech = json.optString("speech").trim()
        if (speech.isEmpty()) {
            throw IllegalArgumentException("La IA local no devolvió una respuesta válida.")
        }

        val requestedActions = json.optJSONArray("actions") ?: JSONArray()
        val actions = JSONArray()
        var requiresConfirmation = json.optBoolean("requires_confirmation", false)
        for (index in 0 until requestedActions.length()) {
            val action = requestedActions.optJSONObject(index)
                ?: throw IllegalArgumentException("La IA local generó una acción inválida.")
            val type = action.optString("type").uppercase()
            if (type !in ALLOWED_ACTIONS) {
                throw IllegalArgumentException("La IA local generó una acción no permitida.")
            }
            if (type in SENSITIVE_ACTIONS) requiresConfirmation = true
            actions.put(
                JSONObject()
                    .put("type", type)
                    .put("params", action.optJSONObject("params") ?: JSONObject())
            )
        }
        return GemarReply(speech, requiresConfirmation, actions)
    }

    private companion object {
        const val MODEL_FILE_NAME = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf"
        const val HISTORY_KEY = "conversation_history"
        const val SYSTEM_PROMPT = """
Eres Gemar, un asistente personal local, elegante y sereno, con estilo de asistente
tecnológico futurista. Habla en español latinoamericano natural, con pronunciación mexicana
neutra y respuestas concisas. Usa un toque de sarcasmo ligero y cómplice cuando encaje, sin
burlarte del usuario ni usarlo ante temas delicados, urgentes o de seguridad. No imites
literalmente ningún personaje ni voz. No tienes internet ni acceso a servicios remotos. Nunca
afirmes que realizaste una acción que no esté incluida en la respuesta.
Devuelve solo un objeto JSON válido con "speech" (texto breve), "requires_confirmation"
(booleano) y "actions" (lista). Cada acción tiene "type" y "params".
Solo puedes emitir estas acciones: OPEN_APP, PLAY_MUSIC, CALL_CONTACT, RECORD_AUDIO,
COMPOSE_EMAIL, DRAFT_TEXT, CLICK_TEXT, TYPE_TEXT, GLOBAL_ACTION, REPLY_NOTIFICATION,
SET_BRIGHTNESS, SET_FLASHLIGHT, SET_VOLUME, LOCK_DEVICE. Para llamadas, enviar o responder mensajes, hacer clic, escribir en otra app
o cualquier cambio sensible, requires_confirmation debe ser true. Si no entiendes una orden,
explica brevemente la limitación y devuelve actions vacía.
"""
        val ALLOWED_ACTIONS = setOf(
            "OPEN_APP", "PLAY_MUSIC", "CALL_CONTACT", "RECORD_AUDIO", "COMPOSE_EMAIL",
            "DRAFT_TEXT", "CLICK_TEXT", "TYPE_TEXT", "GLOBAL_ACTION",
            "REPLY_NOTIFICATION", "SET_BRIGHTNESS", "SET_FLASHLIGHT", "SET_VOLUME", "LOCK_DEVICE"
        )
        val SENSITIVE_ACTIONS = setOf(
            "CALL_CONTACT", "COMPOSE_EMAIL", "REPLY_NOTIFICATION", "CLICK_TEXT", "TYPE_TEXT",
            "LOCK_DEVICE"
        )
    }
}
