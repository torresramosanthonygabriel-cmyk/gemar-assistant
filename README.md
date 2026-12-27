# Gemar

Gemar contiene el cliente Android y un backend FastAPI multiusuario.

## Componentes

- `android/`: aplicación Kotlin/Jetpack Compose.
- `server/`: API FastAPI, con SQLite para desarrollo y PostgreSQL para Render.
- `render.yaml`: Blueprint de Render para crear el servicio web y la base de datos.

## Despliegue en Render

1. Importa este repositorio desde GitHub en Render y despliega el Blueprint `render.yaml`.
2. En el servicio web, configura `GEMINI_API_KEY`. `ELEVENLABS_API_KEY` y `GEMAR_VOICE_ID`
   son opcionales.
3. Render asignará una URL HTTPS al servicio. Comprueba `/health` y usa esa URL como
   propiedad Gradle `GEMAR_API_BASE_URL` al compilar Android.

El Blueprint usa recursos gratuitos, sujetos a suspensión y límites de retención del proveedor.
No uses la base gratuita para guardar datos importantes.

## Desarrollo local

Consulta `server/README.md` y `android/README.md` para instalar y ejecutar cada componente.
