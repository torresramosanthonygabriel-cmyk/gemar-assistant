# Gemar Android

Gemar es un asistente Android con login compartido, interfaz azul, entrada por voz y texto,
Accesibilidad, notificaciones y acciones nativas.

## Importar

1. Instala Android Studio Narwhal o una versión compatible.
2. Abre `/root/gemar/android`.
3. Configura Android SDK 35.
4. Sincroniza Gradle.

## Backend

Lee `../server/README.md` y arranca el servidor FastAPI antes de probar la app.

## Configuración local

La URL del backend se configura con la propiedad Gradle `GEMAR_API_BASE_URL`. Su valor
predeterminado apunta a:

```text
https://gemar-api.onrender.com
```

Si Render asigna otro dominio, cambia `GEMAR_API_BASE_URL` en `gradle.properties` antes de
compilar. Para pruebas locales, se puede proporcionar la propiedad al compilar; recuerda que
Android bloquea HTTP no cifrado por defecto.

## Permisos

El app solicita permisos normales y abre los ajustes para:

- Accesibilidad
- Acceso a notificaciones
- Modificar ajustes del sistema
- Mostrar sobre otras apps

Android no permite que una app normal acceda libremente a bloqueo de pantalla, modo avión,
SMS protegidos, instalación silenciosa ni control completo invisible de todas las apps.
