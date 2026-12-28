# Gemar

Gemar Android es un asistente local: no requiere cuentas, backend ni conexión a internet
durante el uso.

## Componentes

- `android/`: aplicación Kotlin/Jetpack Compose con IA GGUF en el dispositivo.

## Abrir en Android Studio

Abre la carpeta `android/` en Android Studio (no la raíz del repositorio) y sigue
[la guía de compilación](android/README.md). La primera compilación descarga el modelo
Qwen2.5 0.5B Q4_K_M (~350–500 MB) y lo incluye en el APK. Una vez instalada, la IA y los
datos de conversación funcionan localmente. El reconocimiento de voz offline depende de que
el teléfono tenga un servicio compatible; también se puede escribir. La voz de salida usa
una voz española offline instalada en el motor nativo de Android.
