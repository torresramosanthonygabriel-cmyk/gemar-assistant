# Backend de Gemar

## Requisitos

- Python 3.10 o superior
- Una clave de Gemini
- Opcional: clave y voice ID de ElevenLabs

## Instalación

```bash
cd /root/gemar/server
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
```

En Windows, activa el entorno con `venv\Scripts\activate`.

## Configuración

```bash
export GEMINI_API_KEY="TU_CLAVE"
export ELEVENLABS_API_KEY="TU_CLAVE"
export GEMAR_VOICE_ID="TU_VOICE_ID"
export GEMAR_DB_PATH="gemar.db"
```

En PowerShell:

```powershell
$env:GEMINI_API_KEY="TU_CLAVE"
$env:ELEVENLABS_API_KEY="TU_CLAVE"
$env:GEMAR_VOICE_ID="TU_VOICE_ID"
```

Para usar PostgreSQL, define también `DATABASE_URL`. Si no está definida, el servidor usa
SQLite local.

## Arranque

```bash
uvicorn server:app --host 0.0.0.0 --port 8000
```

Abre `http://localhost:8000/docs` en el navegador para probar registro y login.

## Producción

- El archivo `../render.yaml` prepara el despliegue en Render. Render proporciona HTTPS
  automáticamente para el servicio web y asigna `https://gemar-api.onrender.com` si ese
  nombre está disponible.
- En Render, conecta el repositorio, despliega el Blueprint y agrega `GEMINI_API_KEY`,
  `ELEVENLABS_API_KEY` y `GEMAR_VOICE_ID` en Environment. No incluyas claves en el código.
- El plan gratuito puede suspender el servidor cuando no se usa y la base gratuita puede
  expirar o perder datos según las condiciones actuales de Render. No lo uses para datos
  importantes; migra a una base persistente antes de depender de ella.
- En Android, la URL se configura mediante la propiedad Gradle `GEMAR_API_BASE_URL`.
  El valor predeterminado corresponde al nombre `gemar-api` del Blueprint; si Render
  genera otro dominio, actualiza esa propiedad y vuelve a compilar.
- No expongas este servidor directamente a Internet sin proxy HTTPS.
- En local, SQLite se usa solo si `DATABASE_URL` no está definida.
- Mantén las claves fuera del código y fuera de los repositorios.
