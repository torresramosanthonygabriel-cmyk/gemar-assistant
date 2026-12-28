import java.io.File
import java.net.URL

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
val isValidGemarModel: (File) -> Boolean = { model ->
    if (!model.isFile || model.length() !in 100_000_000L..550_000_000L) {
        false
    } else {
        model.inputStream().use { input ->
            input.readNBytes(4).contentEquals(byteArrayOf(71, 71, 85, 70))
        }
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
            }.getInputStream().use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            if (temporary.length() < 100_000_000L) {
                throw GradleException("The downloaded Gemar model is incomplete.")
            }
            if (temporary.length() > 550_000_000L) {
                throw GradleException("The downloaded Gemar model is larger than expected.")
            }
            val magic = temporary.inputStream().use { input ->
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

    sourceSets.getByName("main").assets.srcDir(generatedModelAssets)

    androidResources {
        noCompress += "gguf"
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
    if (name.startsWith("merge") && name.endsWith("Assets")) {
        dependsOn(downloadGemarModel)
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

    debugImplementation("androidx.compose.ui:ui-tooling")
}
