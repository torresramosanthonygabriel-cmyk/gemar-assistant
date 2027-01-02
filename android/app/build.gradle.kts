import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val gemarModelFileName = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf"
val gemarModelUrl =
    "https://huggingface.co/bartowski/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/$gemarModelFileName"
val generatedModelAssets = layout.buildDirectory.dir("generated/gemarModel/assets")
val gemarModelFile = generatedModelAssets.map { it.file(gemarModelFileName) }
val generatedSpeechAssets = layout.buildDirectory.dir("generated/gemarSpeech/assets")
val sherpaAar = layout.buildDirectory.file("gemarSpeech/sherpa-onnx-2.0.4.aar")
val sherpaAarUrl =
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar"
val sherpaAarSha256 = "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc"
val voskModelFileName = "vosk-model-small-es-0.42.zip"
val voskModelUrl = "https://alphacephei.com/vosk/models/$voskModelFileName"
val voskModelZip = layout.buildDirectory.file("gemarSpeech/$voskModelFileName")
val piperModelFileName = "vits-piper-es_MX-claude-high-int8.tar.bz2"
val piperModelUrl =
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$piperModelFileName"
val piperModelArchive = layout.buildDirectory.file("gemarSpeech/$piperModelFileName")
val piperModelSha256 = "0f9fc9c07d2e17bdc0f5f33a657addae92085da85704cb86a861e59d32f3bbfa"
val espeakModelFileName = "espeak-ng-data.zip"
val espeakModelUrl =
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$espeakModelFileName"
val espeakModelArchive = layout.buildDirectory.file("gemarSpeech/$espeakModelFileName")
val espeakModelSha256 = "bc4525eafe31b4e3f5e43aea495f3169e97dd2544f1bbfe95514ce8a61baee39"
val sha256Of: (File) -> String = { file ->
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input: InputStream ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}
val isValidGemarModel: (File) -> Boolean = { model ->
    if (!model.isFile || model.length() !in 100_000_000L..550_000_000L) {
        false
    } else {
        model.inputStream().use { input: InputStream ->
            input.readNBytes(4).contentEquals(byteArrayOf(71, 71, 85, 70))
        }
    }
}
val isValidGemarVoskModel: (File) -> Boolean = { modelZip ->
    if (!modelZip.isFile || modelZip.length() < 10_000_000L) {
        false
    } else {
        try {
            ZipFile(modelZip).use { zip: ZipFile ->
                zip.getEntry("vosk-model-small-es-0.42/am/final.mdl") != null
            }
        } catch (_: IOException) {
            false
        }
    }
}
val downloadSherpaAar = tasks.register("downloadGemarSherpaAar") {
    inputs.property("modelUrl", sherpaAarUrl)
    inputs.property("sha256", sherpaAarSha256)
    outputs.file(sherpaAar)
    outputs.upToDateWhen {
        sherpaAar.get().asFile.isFile && sha256Of(sherpaAar.get().asFile) == sherpaAarSha256
    }
    doLast {
        val destination = sherpaAar.get().asFile
        destination.parentFile.mkdirs()
        val temporary = File(destination.parentFile, "${destination.name}.download")
        try {
            URL(sherpaAarUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 600_000
            }.getInputStream().use { input: InputStream ->
                temporary.outputStream().use { output: OutputStream -> input.copyTo(output) }
            }
            if (temporary.length() != 58_117_176L ||
                sha256Of(temporary) != sherpaAarSha256
            ) {
                throw GradleException("The downloaded Sherpa ONNX Android library failed validation.")
            }
            if (destination.exists() && !destination.delete()) {
                throw GradleException("Could not replace the Sherpa ONNX Android library.")
            }
            if (!temporary.renameTo(destination)) {
                throw GradleException("Could not install the Sherpa ONNX Android library.")
            }
        } finally {
            temporary.delete()
        }
    }
}
val downloadGemarVoskModel = tasks.register("downloadGemarVoskModel") {
    inputs.property("modelUrl", voskModelUrl)
    outputs.file(voskModelZip)
    outputs.upToDateWhen { isValidGemarVoskModel(voskModelZip.get().asFile) }
    doLast {
        val destination = voskModelZip.get().asFile
        destination.parentFile.mkdirs()
        val temporary = File(destination.parentFile, "${destination.name}.download")
        try {
            URL(voskModelUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 600_000
            }.getInputStream().use { input: InputStream ->
                temporary.outputStream().use { output: OutputStream -> input.copyTo(output) }
            }
            if (temporary.length() < 10_000_000L) {
                throw GradleException("The downloaded Vosk Spanish model is incomplete.")
            }
            val hasModel = ZipFile(temporary).use { zip: ZipFile ->
                zip.getEntry("vosk-model-small-es-0.42/am/final.mdl") != null
            }
            if (!hasModel) {
                throw GradleException("The downloaded file is not the expected Vosk Spanish model.")
            }
            if (destination.exists() && !destination.delete()) {
                throw GradleException("Could not replace the Vosk Spanish model.")
            }
            if (!temporary.renameTo(destination)) {
                throw GradleException("Could not install the Vosk Spanish model.")
            }
        } finally {
            temporary.delete()
        }
    }
}
val downloadGemarPiperModel = tasks.register("downloadGemarPiperModel") {
    inputs.property("modelUrl", piperModelUrl)
    inputs.property("sha256", piperModelSha256)
    outputs.file(piperModelArchive)
    outputs.upToDateWhen {
        piperModelArchive.get().asFile.isFile &&
            sha256Of(piperModelArchive.get().asFile) == piperModelSha256
    }
    doLast {
        val destination = piperModelArchive.get().asFile
        destination.parentFile.mkdirs()
        val temporary = File(destination.parentFile, "${destination.name}.download")
        try {
            URL(piperModelUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 600_000
            }.getInputStream().use { input: InputStream ->
                temporary.outputStream().use { output: OutputStream -> input.copyTo(output) }
            }
            if (temporary.length() != 21_216_685L ||
                sha256Of(temporary) != piperModelSha256
            ) {
                throw GradleException("The downloaded Mexican Spanish voice model failed validation.")
            }
            if (destination.exists() && !destination.delete()) {
                throw GradleException("Could not replace the Mexican Spanish voice model.")
            }
            if (!temporary.renameTo(destination)) {
                throw GradleException("Could not install the Mexican Spanish voice model.")
            }
        } finally {
            temporary.delete()
        }
    }
}
val downloadGemarEspeakData = tasks.register("downloadGemarEspeakData") {
    inputs.property("modelUrl", espeakModelUrl)
    inputs.property("sha256", espeakModelSha256)
    outputs.file(espeakModelArchive)
    outputs.upToDateWhen {
        espeakModelArchive.get().asFile.isFile &&
            sha256Of(espeakModelArchive.get().asFile) == espeakModelSha256
    }
    doLast {
        val destination = espeakModelArchive.get().asFile
        destination.parentFile.mkdirs()
        val temporary = File(destination.parentFile, "${destination.name}.download")
        try {
            URL(espeakModelUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 600_000
            }.getInputStream().use { input: InputStream ->
                temporary.outputStream().use { output: OutputStream -> input.copyTo(output) }
            }
            if (temporary.length() != 9_037_020L ||
                sha256Of(temporary) != espeakModelSha256
            ) {
                throw GradleException("The downloaded eSpeak pronunciation data failed validation.")
            }
            if (destination.exists() && !destination.delete()) {
                throw GradleException("Could not replace the eSpeak pronunciation data.")
            }
            if (!temporary.renameTo(destination)) {
                throw GradleException("Could not install the eSpeak pronunciation data.")
            }
        } finally {
            temporary.delete()
        }
    }
}
val extractGemarEspeakData = tasks.register("extractGemarEspeakData") {
    dependsOn(downloadGemarEspeakData)
    inputs.file(espeakModelArchive)
    outputs.dir(generatedSpeechAssets.map { it.dir("espeak-ng-data") })
    doLast {
        val destination = generatedSpeechAssets.get().asFile
        destination.mkdirs()
        project.copy {
            from(zipTree(espeakModelArchive.get().asFile))
            include("espeak-ng-data/**")
            into(destination)
        }
        if (!File(destination, "espeak-ng-data/voices").isDirectory) {
            throw GradleException("The eSpeak Spanish pronunciation data could not be extracted.")
        }
    }
}
val extractGemarPiperModel = tasks.register("extractGemarPiperModel") {
    dependsOn(downloadGemarPiperModel)
    inputs.file(piperModelArchive)
    outputs.dir(
        generatedSpeechAssets.map { it.dir("vits-piper-es_MX-claude-high") }
    )
    doLast {
        val destination = generatedSpeechAssets.get().asFile
        destination.mkdirs()
        project.copy {
            from(tarTree(resources.bzip2(piperModelArchive.get().asFile)))
            include("vits-piper-es_MX-claude-high/**")
            exclude("vits-piper-es_MX-claude-high/espeak-ng-data/**")
            into(destination)
        }
        val model = File(
            destination,
            "vits-piper-es_MX-claude-high/es_MX-claude-high-int8.onnx"
        )
        if (!model.isFile || model.length() < 10_000_000L) {
            throw GradleException("The Mexican Spanish voice model could not be extracted.")
        }
    }
}
val stageGemarVoskModel = tasks.register("stageGemarVoskModel") {
    dependsOn(downloadGemarVoskModel)
    inputs.file(voskModelZip)
    val stagedModel = generatedSpeechAssets.map { it.file("vosk/$voskModelFileName") }
    outputs.file(stagedModel)
    outputs.upToDateWhen { stagedModel.get().asFile.isFile }
    doLast {
        val destination = stagedModel.get().asFile
        destination.parentFile.mkdirs()
        voskModelZip.get().asFile.copyTo(destination, overwrite = true)
    }
}
val downloadGemarModel = tasks.register("downloadGemarModel") {
    inputs.property("modelUrl", gemarModelUrl)
    outputs.file(gemarModelFile)
    outputs.upToDateWhen { isValidGemarModel(gemarModelFile.get().asFile) }
    doLast {
        val destination = gemarModelFile.get().asFile
        destination.parentFile.mkdirs()
        val temporary = File(destination.parentFile, "${destination.name}.download")
        try {
            URL(gemarModelUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 600_000
            }.getInputStream().use { input: InputStream ->
                temporary.outputStream().use { output: OutputStream -> input.copyTo(output) }
            }
            if (temporary.length() < 100_000_000L) {
                throw GradleException("The downloaded Gemar model is incomplete.")
            }
            if (temporary.length() > 550_000_000L) {
                throw GradleException("The downloaded Gemar model is larger than expected.")
            }
            val magic = temporary.inputStream().use { input: InputStream ->
                val bytes = ByteArray(4)
                var offset = 0
                while (offset < bytes.size) {
                    val count = input.read(bytes, offset, bytes.size - offset)
                    if (count < 0) throw GradleException("The downloaded GGUF model is incomplete.")
                    offset += count
                }
                bytes
            }
            if (!magic.contentEquals(byteArrayOf(71, 71, 85, 70))) {
                throw GradleException("The downloaded file is not a valid GGUF model.")
            }
            if (destination.exists() && !destination.delete()) {
                throw GradleException("Could not replace the existing Gemar model.")
            }
            if (!temporary.renameTo(destination)) {
                throw GradleException("Could not install the downloaded Gemar model.")
            }
        } finally {
            temporary.delete()
        }
    }
}

android {
    namespace = "com.gemar.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gemar.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        compose = true
    }

    sourceSets.getByName("main").assets.srcDirs(generatedModelAssets, generatedSpeechAssets)

    androidResources {
        noCompress += "gguf"
    }

    packaging {
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

tasks.configureEach {
    if (name == "preBuild") {
        dependsOn(downloadSherpaAar)
    }
    if (name.startsWith("merge") && name.endsWith("Assets")) {
        dependsOn(
            downloadGemarModel,
            extractGemarEspeakData,
            extractGemarPiperModel,
            stageGemarVoskModel
        )
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.llamatik:core:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation(files(sherpaAar))
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
