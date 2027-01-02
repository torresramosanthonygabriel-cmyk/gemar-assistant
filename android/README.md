# Gemar Android

Gemar es un asistente Android sin registro ni backend. La IA, el historial y la voz de salida
funcionan en el dispositivo y la app no solicita permiso de internet.

## Interfaz y accesos rápidos

- La sección **Voz** permite hablar con Gemar y escuchar su respuesta.
- La sección **Chat** mantiene una conversación escrita con la IA local.
- El **Panel** permite personalizar el nombre, los colores y los controles del dispositivo.
- El botón flotante morado puede abrirse sobre otras apps y ofrece micrófono, chat, cámara,
  captura, apertura de Gemar y ajustes. Actívalo desde **Panel > Controles > Widget flotante**.

La capa flotante requiere permiso "Mostrar sobre otras aplicaciones". Las acciones que afectan
otras apps, llamadas, mensajes o accesibilidad deben confirmarse y usar los permisos del sistema.

## Compilar

1. Instala Android Studio, Android SDK 35 y JDK 17.
2. Clona este repositorio y abre el directorio `android/` en Android Studio.
3. En **Settings > Build Tools > Gradle > Gradle JDK**, selecciona JDK 17 y sincroniza Gradle.
4. Pulsa **Run** o compila el APK. La primera compilación requiere internet
   para descargar el modelo GGUF de Qwen (~350–500 MB), el reconocedor Vosk de español, el SDK de
   Sherpa ONNX, la voz mexicana Piper (~21 MB) y los datos de pronunciación eSpeak.
5. Conecta un dispositivo Android 8.0 (API 26) o posterior, pulsa **Run** y concede el permiso
   de micrófono. También puedes generar el APK desde **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
6. La primera apertura extrae el modelo Vosk al almacenamiento privado de la app. Después, IA,
   reconocimiento y síntesis de voz funcionan sin internet ni servicios de voz instalados aparte.

Desde una terminal situada en `android/`, ejecuta `./gradlew assembleDebug` (Linux/macOS) o
`gradlew.bat assembleDebug` (Windows). El Gradle Wrapper del proyecto descarga y utiliza la
versión declarada en `gradle/wrapper/gradle-wrapper.properties`.

El APK de depuración queda en `app/build/outputs/apk/debug/app-debug.apk`. Gradle valida los
SHA-256 del SDK de Sherpa ONNX y de la voz Piper antes de empaquetarlos.

## Voz

- La entrada usa el modelo pequeño de español de Vosk, incluido en el APK y ejecutado en el
  teléfono; no depende del reconocedor de Google/Android ni de paquetes descargados en el sistema.
- La salida incluye la voz Piper `es_MX-claude-high` cuantizada a int8 y se sintetiza localmente con
  Sherpa ONNX. La pronunciación tiene base mexicana, y Gemar mantiene un tono latinoamericano
  cercano con sarcasmo ligero y respetuoso.
- La voz se descarga y empaqueta durante la compilación; no hay una descarga de voz al abrir la app.
- También puedes escribir órdenes en **Chat** si no quieres usar el micrófono.

El modelo GGUF de Qwen se distribuye desde
`bartowski/Qwen2.5-0.5B-Instruct-GGUF` bajo Apache-2.0. Sherpa ONNX y la biblioteca Android de
Vosk se distribuyen bajo Apache-2.0. Consulta los avisos/licencias publicados junto a los modelos
Piper y Vosk antes de redistribuir una compilación de la app.

## Privacidad y permisos

El historial se guarda en el almacenamiento privado de la app. Las acciones de accesibilidad y
notificaciones siguen siendo opcionales y requieren activarse en los ajustes de Android.
Acciones que llaman, escriben en otras apps o responden notificaciones requieren confirmación.
Si Gemar abre otra aplicación, esa aplicación conserva sus propios permisos y comportamiento de
red.

Android no permite que una app normal acceda libremente a bloqueo de pantalla, modo avión, SMS
protegidos, instalación silenciosa ni control completo invisible de todas las apps.
