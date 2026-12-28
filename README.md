# Gemar

Gemar Android es un asistente local: no requiere cuentas, backend ni conexión a internet
durante el uso.

## Componentes

- `android/`: aplicación Kotlin/Jetpack Compose con IA GGUF en el dispositivo.

## Android sin conexión

Consulta `android/README.md` para compilar e instalar la app. La primera compilación descarga
el modelo Qwen2.5 0.5B Q4_K_M (~350–500 MB), el reconocedor Vosk para español y la voz Piper
mexicana `es_MX-claude-high`. Después de instalarla, la IA, el reconocimiento y la síntesis de voz
funcionan localmente; Gemar no necesita internet durante el uso.
