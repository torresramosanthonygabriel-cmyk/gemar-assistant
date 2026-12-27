import base64
import hashlib
import hmac
import json
import os
import secrets
import sqlite3
import time
import uuid

import psycopg
import requests
from fastapi import Depends, FastAPI, Header, HTTPException, Response
from google import genai
from pydantic import BaseModel, ConfigDict, Field, field_validator
from psycopg.rows import dict_row

DB_PATH = os.getenv("GEMAR_DB_PATH", "gemar.db")
DATABASE_URL = os.getenv("DATABASE_URL", "")
GEMINI_API_KEY = os.getenv("GEMINI_API_KEY", "")
ELEVENLABS_API_KEY = os.getenv("ELEVENLABS_API_KEY", "")
GEMAR_VOICE_ID = os.getenv("GEMAR_VOICE_ID", "")
SESSION_HOURS = int(os.getenv("GEMAR_SESSION_HOURS", "336"))

client = genai.Client(api_key=GEMINI_API_KEY) if GEMINI_API_KEY else None
app = FastAPI(title="Gemar Central Server")


class GemarDB:
    def __init__(self, connection, postgres: bool):
        self.connection = connection
        self.postgres = postgres

    def execute(self, query: str, params=()):
        if self.postgres:
            query = query.replace("?", "%s")
        return self.connection.execute(query, params)

    def commit(self):
        self.connection.commit()


def get_db():
    if DATABASE_URL:
        database_url = DATABASE_URL.replace("postgres://", "postgresql://", 1)
        connection = psycopg.connect(database_url, row_factory=dict_row)
        db = GemarDB(connection, postgres=True)
        schema = (
            """
            CREATE TABLE IF NOT EXISTS users (
                id BIGSERIAL PRIMARY KEY,
                email TEXT UNIQUE NOT NULL,
                display_name TEXT NOT NULL,
                password_hash TEXT NOT NULL,
                profile_json TEXT NOT NULL DEFAULT '{}',
                created_at BIGINT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS sessions (
                token TEXT PRIMARY KEY,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                device_type TEXT NOT NULL,
                expires_at BIGINT NOT NULL,
                created_at BIGINT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS memories (
                id BIGSERIAL PRIMARY KEY,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                device_type TEXT NOT NULL,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at BIGINT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS audit_logs (
                id BIGSERIAL PRIMARY KEY,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                device_type TEXT NOT NULL,
                action_id TEXT NOT NULL,
                action_type TEXT NOT NULL,
                status TEXT NOT NULL,
                detail TEXT NOT NULL,
                created_at BIGINT NOT NULL
            )
            """,
        )
        for statement in schema:
            db.execute(statement)
        db.commit()
    else:
        connection = sqlite3.connect(DB_PATH, check_same_thread=False)
        connection.row_factory = sqlite3.Row
        connection.execute("PRAGMA foreign_keys = ON")
        db = GemarDB(connection, postgres=False)
        connection.executescript("""
            CREATE TABLE IF NOT EXISTS users (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                email TEXT UNIQUE NOT NULL,
                display_name TEXT NOT NULL,
                password_hash TEXT NOT NULL,
                profile_json TEXT NOT NULL DEFAULT '{}',
                created_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS sessions (
                token TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                device_type TEXT NOT NULL,
                expires_at INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                device_type TEXT NOT NULL,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS audit_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                device_type TEXT NOT NULL,
                action_id TEXT NOT NULL,
                action_type TEXT NOT NULL,
                status TEXT NOT NULL,
                detail TEXT NOT NULL,
                created_at INTEGER NOT NULL
            );
        """)
        db.commit()

    try:
        yield db
    finally:
        connection.close()


def hash_password(password: str) -> str:
    salt = secrets.token_hex(16)
    digest = hashlib.pbkdf2_hmac(
        "sha256", password.encode("utf-8"), salt.encode("utf-8"), 210_000
    ).hex()
    return f"{salt}${digest}"


def verify_password(password: str, stored: str) -> bool:
    try:
        salt, digest = stored.split("$", 1)
        check = hashlib.pbkdf2_hmac(
            "sha256", password.encode("utf-8"), salt.encode("utf-8"), 210_000
        ).hex()
        return hmac.compare_digest(check, digest)
    except ValueError:
        return False


class RegisterReq(BaseModel):
    model_config = ConfigDict(extra="forbid")
    email: str = Field(min_length=3, max_length=254)
    password: str = Field(min_length=8, max_length=128)
    display_name: str = Field(min_length=1, max_length=80)

    @field_validator("email")
    @classmethod
    def validate_email(cls, value: str) -> str:
        value = value.lower().strip()
        if " " in value or "@" not in value:
            raise ValueError("Correo inválido")
        return value


class LoginReq(BaseModel):
    model_config = ConfigDict(extra="forbid")
    email: str
    password: str
    device_type: str = "android"

    @field_validator("device_type")
    @classmethod
    def validate_device(cls, value: str) -> str:
        value = value.lower()
        if value not in {"android", "pc"}:
            raise ValueError("device_type debe ser android o pc")
        return value


class AskReq(BaseModel):
    model_config = ConfigDict(extra="forbid")
    text: str = Field(min_length=1, max_length=4000)
    device_type: str = "android"
    context_items: list[str] = Field(default_factory=list, max_length=50)

    @field_validator("device_type")
    @classmethod
    def validate_device(cls, value: str) -> str:
        value = value.lower()
        if value not in {"android", "pc"}:
            raise ValueError("device_type inválido")
        return value


class Action(BaseModel):
    model_config = ConfigDict(extra="forbid")
    type: str
    action_id: str = Field(default_factory=lambda: str(uuid.uuid4()))
    params: dict = Field(default_factory=dict)


class AssistantReply(BaseModel):
    model_config = ConfigDict(extra="forbid")
    speech: str = Field(max_length=1500)
    requires_confirmation: bool = False
    actions: list[Action] = Field(default_factory=list, max_length=12)


def auth_user(
    authorization: str = Header(default=""),
    db: GemarDB = Depends(get_db),
):
    if not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Falta token")
    token = authorization.removeprefix("Bearer ").strip()
    row = db.execute(
        """
        SELECT u.* FROM sessions s
        JOIN users u ON u.id = s.user_id
        WHERE s.token = ? AND s.expires_at > ?
        """,
        (token, int(time.time())),
    ).fetchone()
    if not row:
        raise HTTPException(status_code=401, detail="Sesión inválida o expirada")
    return row


def synthesize_voice(text: str) -> str:
    if not text or not ELEVENLABS_API_KEY or not GEMAR_VOICE_ID:
        return ""
    url = f"https://api.elevenlabs.io/v1/text-to-speech/{GEMAR_VOICE_ID}"
    headers = {
        "xi-api-key": ELEVENLABS_API_KEY,
        "Content-Type": "application/json",
        "Accept": "audio/mpeg",
    }
    payload = {
        "text": text,
        "model_id": "eleven_multilingual_v2",
        "voice_settings": {"stability": 0.68, "similarity_boost": 0.82},
    }
    try:
        response = requests.post(url, json=payload, headers=headers, timeout=20)
        if response.status_code == 200:
            return base64.b64encode(response.content).decode("utf-8")
    except requests.RequestException:
        return ""
    return ""


@app.post("/auth/register")
def register(req: RegisterReq, db: GemarDB = Depends(get_db)):
    now = int(time.time())
    try:
        db.execute(
            """
            INSERT INTO users
            (email, display_name, password_hash, profile_json, created_at)
            VALUES (?, ?, ?, ?, ?)
            """,
            (
                req.email,
                req.display_name.strip(),
                hash_password(req.password),
                json.dumps({"honorific": "señor", "theme": "blue"}, ensure_ascii=False),
                now,
            ),
        )
        db.commit()
        return {"ok": True, "message": "Usuario creado"}
    except (sqlite3.IntegrityError, psycopg.errors.UniqueViolation):
        raise HTTPException(status_code=409, detail="Ese correo ya está registrado")


@app.post("/auth/login")
def login(req: LoginReq, db: GemarDB = Depends(get_db)):
    user = db.execute(
        "SELECT * FROM users WHERE email = ?", (req.email.lower().strip(),)
    ).fetchone()
    if not user or not verify_password(req.password, user["password_hash"]):
        raise HTTPException(status_code=401, detail="Credenciales incorrectas")

    token = secrets.token_urlsafe(32)
    now = int(time.time())
    db.execute(
        """
        INSERT INTO sessions
        (token, user_id, device_type, expires_at, created_at)
        VALUES (?, ?, ?, ?, ?)
        """,
        (token, user["id"], req.device_type, now + SESSION_HOURS * 3600, now),
    )
    db.commit()

    return {
        "token": token,
        "user": {
            "id": user["id"],
            "email": user["email"],
            "display_name": user["display_name"],
            "profile": json.loads(user["profile_json"]),
        },
    }


@app.post("/auth/logout")
def logout(
    authorization: str = Header(default=""),
    db: GemarDB = Depends(get_db),
):
    if authorization.startswith("Bearer "):
        token = authorization.removeprefix("Bearer ").strip()
        db.execute("DELETE FROM sessions WHERE token = ?", (token,))
        db.commit()
    return {"ok": True}


ANDROID_ACTIONS = {
    "OPEN_APP", "PLAY_MUSIC", "CALL_CONTACT", "RECORD_AUDIO",
    "COMPOSE_EMAIL", "DRAFT_TEXT", "CLICK_TEXT", "TYPE_TEXT",
    "GLOBAL_ACTION", "REPLY_NOTIFICATION", "SET_BRIGHTNESS", "NONE",
}

SENSITIVE_ACTIONS = {
    "CALL_CONTACT", "COMPOSE_EMAIL", "REPLY_NOTIFICATION",
    "CLICK_TEXT", "TYPE_TEXT",
}


@app.post("/ask")
def ask(
    req: AskReq,
    user=Depends(auth_user),
    db: GemarDB = Depends(get_db),
):
    profile = json.loads(user["profile_json"])
    honorific = profile.get("honorific", "señor")
    history = db.execute(
        """
        SELECT device_type, role, content
        FROM memories
        WHERE user_id = ?
        ORDER BY id DESC
        LIMIT 8
        """,
        (user["id"],),
    ).fetchall()
    history_text = "\n".join(
        f"[{row['device_type']}] {row['role']}: {row['content']}"
        for row in reversed(history)
    )

    action_list = (
        ", ".join(sorted(ANDROID_ACTIONS))
        if req.device_type == "android"
        else "OPEN_APP, FOCUS_WINDOW, SET_CLIPBOARD, TYPE_TEXT, HOTKEY, MEDIA, CLICK"
    )
    prompt = f"""
Eres Gemar, asistente personal elegante. Habla en español con un tono sereno y preciso.
Trata a {user['display_name']} como "{honorific}".
El dispositivo es {req.device_type}. Solo puedes usar estas acciones: {action_list}.
Devuelve exclusivamente JSON válido con:
{{
  "speech": "respuesta breve",
  "requires_confirmation": false,
  "actions": [
    {{"type": "OPEN_APP", "params": {{"app_name": "whatsapp"}}}}
  ]
}}
Pon requires_confirmation=true si hay llamada, envío, clic sensible, escritura en otra app,
respuesta de mensaje o acción irreversible.
Historial reciente:
{history_text}
Contexto visible:
{', '.join(req.context_items[:35])}
Orden del usuario:
{req.text}
"""

    fallback = {
        "speech": f"Disculpe {honorific}, no pude interpretar la instrucción.",
        "requires_confirmation": False,
        "actions": [],
    }

    if client:
        try:
            result = client.models.generate_content(
                model="gemini-2.5-flash",
                contents=prompt,
            )
            raw = (result.text or "").strip()
            if raw.startswith("```"):
                raw = raw.split("\n", 1)[1].rsplit("```", 1)[0].strip()
            parsed = json.loads(raw)
            reply = AssistantReply.model_validate(parsed)
        except Exception:
            reply = AssistantReply.model_validate(fallback)
    else:
        reply = AssistantReply.model_validate(fallback)

    actions = []
    for action in reply.actions:
        action_type = action.type.upper()
        if req.device_type == "android" and action_type not in ANDROID_ACTIONS:
            continue
        if action_type in SENSITIVE_ACTIONS:
            reply.requires_confirmation = True
        actions.append(action.model_dump())

    now = int(time.time())
    db.execute(
        """
        INSERT INTO memories
        (user_id, device_type, role, content, created_at)
        VALUES (?, ?, 'user', ?, ?)
        """,
        (user["id"], req.device_type, req.text[:4000], now),
    )
    db.execute(
        """
        INSERT INTO memories
        (user_id, device_type, role, content, created_at)
        VALUES (?, ?, 'gemar', ?, ?)
        """,
        (user["id"], req.device_type, reply.speech[:1500], now),
    )
    db.commit()

    return {
        "speech": reply.speech,
        "requires_confirmation": reply.requires_confirmation,
        "actions": actions,
        "audio_base64": synthesize_voice(reply.speech),
    }


@app.post("/audit")
def audit(
    body: dict,
    user=Depends(auth_user),
    db: GemarDB = Depends(get_db),
):
    action_id = str(body.get("action_id", ""))
    action_type = str(body.get("action_type", ""))
    status = str(body.get("status", ""))
    detail = str(body.get("detail", ""))[:2000]
    if status not in {"requested", "confirmed", "cancelled", "executed", "failed"}:
        raise HTTPException(status_code=422, detail="Estado de auditoría inválido")
    db.execute(
        """
        INSERT INTO audit_logs
        (user_id, device_type, action_id, action_type, status, detail, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
        (
            user["id"],
            str(body.get("device_type", "android")),
            action_id,
            action_type,
            status,
            detail,
            int(time.time()),
        ),
    )
    db.commit()
    return {"ok": True}


@app.get("/health")
def health():
    return {"ok": True, "service": "gemar"}
