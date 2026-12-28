package com.gemar.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.getOfflineTtsConfig
import org.json.JSONException
import org.json.JSONObject
import org.vosk.Model
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

internal class GemarSpeech(context: Context) {
    private val appContext = context.applicationContext
    private var voskModel: Model? = null
    private var tts: OfflineTts? = null
    private var speechService: SpeechService? = null
    private val playbackLock = Any()
    private var audioTrack: AudioTrack? = null

    @Synchronized
    fun loadRecognizer(): Boolean {
        if (voskModel != null) return true

        val modelDirectory = File(appContext.filesDir, VOSK_MODEL_DIRECTORY)
        if (!File(modelDirectory, "am/final.mdl").isFile) {
            unpackVoskModel(modelDirectory)
        }
        voskModel = Model(modelDirectory.absolutePath)
        return true
    }

    @Synchronized
    fun loadVoice(): Boolean {
        if (tts != null) return true

        if (piperPhonemizeInitialize(appContext) < 0) {
            throw IllegalStateException("No se pudieron cargar los datos de pronunciación offline.")
        }
        val config = getOfflineTtsConfig(
            modelDir = PIPER_MODEL_DIRECTORY,
            modelName = PIPER_MODEL_FILE,
            numThreads = 2
        )
        tts = OfflineTts(assetManager = appContext.assets, config = config)
        return true
    }

    fun hasVoice(): Boolean = synchronized(this) { tts != null }

    fun listenOnce(onText: (String) -> Unit, onError: (String) -> Unit) {
        val model = synchronized(this) { voskModel }
        if (model == null) {
            onError("El reconocedor offline todavía no está listo.")
            return
        }

        val service = try {
            SpeechService(model, SAMPLE_RATE)
        } catch (error: Exception) {
            onError("No se pudo iniciar el micrófono: ${error.message ?: "error desconocido"}.")
            return
        }
        synchronized(this) {
            speechService?.stop()
            speechService = service
        }

        val completed = AtomicBoolean(false)
        fun finish(text: String?, error: String) {
            if (!completed.compareAndSet(false, true)) return
            service.stop()
            synchronized(this) {
                if (speechService === service) speechService = null
            }
            if (text.isNullOrBlank()) onError(error) else onText(text)
        }

        val listener = object : RecognitionListener {
            override fun onPartialResult(hypothesis: String) = Unit

            override fun onResult(hypothesis: String) {
                try {
                    val text = parseRecognizedText(hypothesis)
                    if (!text.isNullOrBlank()) finish(text, "")
                } catch (error: IllegalArgumentException) {
                    finish(null, error.message ?: "El reconocedor devolvió un resultado inválido.")
                }
            }

            override fun onFinalResult(hypothesis: String) {
                try {
                    finish(
                        parseRecognizedText(hypothesis),
                        "No se reconoció ninguna orden. Inténtalo otra vez."
                    )
                } catch (error: IllegalArgumentException) {
                    finish(null, error.message ?: "El reconocedor devolvió un resultado inválido.")
                }
            }

            override fun onError(exception: Exception) {
                finish(
                    null,
                    "Falló el reconocimiento offline: ${exception.message ?: "error desconocido"}."
                )
            }

            override fun onTimeout() {
                finish(null, "No se detectó una orden a tiempo. Inténtalo otra vez.")
            }
        }

        try {
            if (!service.startListening(listener, LISTENING_TIMEOUT_MS)) {
                finish(null, "No se pudo iniciar el reconocedor offline.")
            }
        } catch (error: Exception) {
            finish(
                null,
                "No se pudo iniciar el micrófono: ${error.message ?: "error desconocido"}."
            )
        }
    }

    @Synchronized
    fun speak(text: String) {
        val voice = tts ?: throw IllegalStateException("La voz offline todavía no está lista.")
        stopPlayback()

        val language = voice.lang().ifBlank { "es" }
        val phonemized = piperPhonemizeText(text, language)
            ?: throw IllegalStateException("No se pudo preparar el texto para la voz.")
        val phonemes = try {
            Array(phonemized.numSentences) { index -> phonemized.getPhonemes(index) }
        } finally {
            phonemized.close()
        }
        val audio = voice.generateWithConfig(
            text = "",
            config = GenerationConfig(
                speed = SPEECH_RATE,
                phonemeCodepoints = phonemes
            )
        )
        if (audio.samples.isEmpty()) {
            throw IllegalStateException("La voz offline no generó audio.")
        }
        playAudio(audio.samples, audio.sampleRate)
    }

    private fun playAudio(samples: FloatArray, sampleRate: Int) {
        val minimumBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        if (minimumBuffer <= 0) {
            throw IllegalStateException("El dispositivo no admite el formato de voz generado.")
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minimumBuffer, 16 * 1024))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        synchronized(playbackLock) {
            audioTrack = track
        }
        try {
            track.play()
            var offset = 0
            while (offset < samples.size) {
                val count = minOf(4096, samples.size - offset)
                val written = track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) {
                    throw IllegalStateException("No se pudo reproducir la respuesta de voz.")
                }
                offset += written
            }
            track.stop()
        } finally {
            synchronized(playbackLock) {
                if (audioTrack === track) audioTrack = null
            }
            track.release()
        }
    }

    private fun stopPlayback() {
        val previous = synchronized(playbackLock) {
            audioTrack.also { audioTrack = null }
        }
        if (previous != null) {
            if (previous.playState == AudioTrack.PLAYSTATE_PLAYING) previous.stop()
            previous.release()
        }
    }

    private fun unpackVoskModel(modelDirectory: File) {
        val staging = File(appContext.filesDir, "$VOSK_MODEL_DIRECTORY.installing")
        staging.deleteRecursively()
        staging.mkdirs()
        val stagingRoot = staging.canonicalPath + File.separator

        try {
            ZipInputStream(appContext.assets.open(VOSK_MODEL_ASSET)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val destination = File(staging, entry.name).canonicalFile
                    require(destination.path.startsWith(stagingRoot)) {
                        "El modelo Vosk contiene una ruta de archivo no válida."
                    }
                    if (entry.isDirectory) {
                        destination.mkdirs()
                    } else {
                        destination.parentFile?.mkdirs()
                        destination.outputStream().use { output -> zip.copyTo(output) }
                    }
                    zip.closeEntry()
                }
            }

            val extractedModel = File(staging, VOSK_MODEL_DIRECTORY)
            check(File(extractedModel, "am/final.mdl").isFile) {
                "El paquete Vosk no contiene el modelo español esperado."
            }
            if (modelDirectory.exists() && !modelDirectory.deleteRecursively()) {
                throw IllegalStateException("No se pudo reemplazar el modelo Vosk instalado.")
            }
            if (!extractedModel.renameTo(modelDirectory)) {
                throw IllegalStateException("No se pudo instalar el modelo Vosk.")
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun parseRecognizedText(result: String): String? {
        return try {
            JSONObject(result).optString("text").trim().takeIf(String::isNotEmpty)
        } catch (error: JSONException) {
            throw IllegalArgumentException("El reconocedor devolvió un resultado inválido.", error)
        }
    }

    @Synchronized
    fun close() {
        speechService?.stop()
        speechService = null
        voskModel?.close()
        voskModel = null
        tts?.release()
        tts = null
        stopPlayback()
    }

    private companion object {
        const val VOSK_MODEL_DIRECTORY = "vosk-model-small-es-0.42"
        const val VOSK_MODEL_ASSET = "vosk/$VOSK_MODEL_DIRECTORY.zip"
        const val PIPER_MODEL_DIRECTORY = "vits-piper-es_MX-claude-high"
        const val PIPER_MODEL_FILE = "es_MX-claude-high-int8.onnx"
        const val SAMPLE_RATE = 16_000.0f
        const val LISTENING_TIMEOUT_MS = 15_000
        const val SPEECH_RATE = 0.96f
    }
}
