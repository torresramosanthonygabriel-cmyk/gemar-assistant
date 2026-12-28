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

## Abrir y compilar en Android Studio

1. Instala Android Studio Narwhal o una versión compatible.
2. En **SDK Manager**, instala **Android SDK Platform 35**. En **Settings > Build, Execution,
   Deployment > Build Tools > Gradle**, selecciona **JDK 17** o el **Embedded JDK** compatible
   incluido con Android Studio. El proyecto usa Android Gradle Plugin 8.7.3; no selecciones un
   JDK no compatible, como JDK 27.
3. En Android Studio, elige **Open** y selecciona la carpeta `android/` de este repositorio.
   No abras la raíz del repositorio: el proyecto Gradle está dentro de `android/`.
4. Acepta **Sync Project with Gradle Files** y espera a que termine la sincronización.
5. Para crear el APK, usa **Build > Build Bundle(s) / APK(s) > Build APK(s)**. Android Studio
   muestra una notificación con **locate** cuando termina; el APK de depuración queda en
   `app/build/outputs/apk/debug/app-debug.apk`. Con un emulador abierto o un teléfono conectado
   con depuración USB, pulsa **Run** para instalarlo.

La primera sincronización/compilación necesita internet para Gradle y sus dependencias. Al
compilar, Gradle descarga el modelo Qwen2.5 0.5B Instruct Q4_K_M desde Hugging Face y lo empaqueta
en la app; el modelo añade aproximadamente 350–500 MB al APK. La app instalada no necesita
internet.

También puedes compilar desde una terminal en esta carpeta con `./gradlew assembleDebug` (Windows:
`gradlew.bat assembleDebug`). El wrapper del proyecto instala/usa Gradle 8.9.

La licencia del modelo es Apache-2.0. El modelo cuantizado se distribuye desde
`bartowski/Qwen2.5-0.5B-Instruct-GGUF`.

## Voz

- La entrada hablada usa el reconocedor en el dispositivo de Android (Android 12 o posterior,
  con un servicio offline compatible). Si no está disponible, se pueden escribir las órdenes.
- La salida usa TextToSpeech nativo y una voz española instalada que no requiera conexión.
  Gemar reduce el tono y la velocidad para un estilo de asistente sereno; la voz exacta depende
  del motor y la voz disponibles en cada teléfono.
- Para instalar voces o modelos de reconocimiento offline, usa los ajustes de voz de Android
  antes de desconectar el teléfono.

## Privacidad y permisos

El historial se guarda en el almacenamiento privado de la app. Las acciones de accesibilidad y
notificaciones siguen siendo opcionales y requieren activarse en los ajustes de Android.
Acciones que llaman, escriben en otras apps o responden notificaciones requieren confirmación.
Si Gemar abre otra aplicación, esa aplicación conserva sus propios permisos y comportamiento de
red.

Android no permite que una app normal acceda libremente a bloqueo de pantalla, modo avión, SMS
protegidos, instalación silenciosa ni control completo invisible de todas las apps.
