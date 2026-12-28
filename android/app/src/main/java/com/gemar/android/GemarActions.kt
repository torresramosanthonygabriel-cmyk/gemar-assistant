package com.gemar.android

import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.*
import android.accessibilityservice.AccessibilityService
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaRecorder
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.MediaStore
import android.widget.Toast
import java.io.File

class GemarActions(private val context: Context) {
    private var recorder: MediaRecorder? = null

    fun setFlashlight(enabled: Boolean): Boolean {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return false
        return try {
            cameraManager.setTorchMode(cameraId, enabled)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun setVolume(percent: Int) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val level = (audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) *
            percent.coerceIn(0, 100) / 100f).toInt()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
    }

    fun lockDevice(): Boolean =
        GemarBridge.globalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)

    fun openApp(appName: String): Boolean {
        val packageName = mapOf(
            "whatsapp" to "com.whatsapp",
            "youtube" to "com.google.android.youtube",
            "spotify" to "com.spotify.music",
            "gmail" to "com.google.android.gm",
            "correo" to "com.google.android.gm",
            "camera" to "com.android.camera",
            "camara" to "com.android.camera"
        )[appName.lowercase()]
        val intent = packageName?.let(context.packageManager::getLaunchIntentForPackage)
            ?: context.packageManager.getLaunchIntentForPackage(appName)
        return if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } else {
            Toast.makeText(context, "Gemar no encontró $appName", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun playMusic(query: String) {
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No se encontró un reproductor de música local",
                Toast.LENGTH_SHORT).show()
        }
    }

    fun makeCall(phone: String, contactName: String) {
        val number = phone.ifBlank { findPhone(contactName).orEmpty() }
        if (number.isBlank()) {
            Toast.makeText(context, "Contacto no encontrado", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: SecurityException) {
            Toast.makeText(context, "Falta permiso de llamadas", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("Range")
    private fun findPhone(name: String): String? {
        if (name.isBlank()) return null
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"),
            null
        )
        cursor?.use {
            if (it.moveToFirst()) {
                return it.getString(it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER))
            }
        }
        return null
    }

    fun handleRecording(state: String) {
        if (state.equals("START", true) && recorder == null) {
            val file = File(context.getExternalFilesDir(null), "gemar_${System.currentTimeMillis()}.m4a")
            recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context)
            else @Suppress("DEPRECATION") MediaRecorder()
            recorder?.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            Toast.makeText(context, "Grabando en ${file.name}", Toast.LENGTH_SHORT).show()
        } else if (state.equals("STOP", true) && recorder != null) {
            recorder?.stop()
            recorder?.release()
            recorder = null
            Toast.makeText(context, "Grabación guardada", Toast.LENGTH_SHORT).show()
        }
    }

    fun composeEmail(to: String, subject: String, body: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Enviar correo")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun draftText(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Gemar", text))
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir borrador")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
