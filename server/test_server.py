from fastapi.testclient import TestClient
import os

os.environ["GEMAR_DB_PATH"] = "/tmp/gemar_test.db"
os.environ["GEMINI_API_KEY"] = ""

from server import app

client = TestClient(app)


def test_health():
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["ok"] is True


def test_register_login_and_ask():
    email = "gemar-test@example.com"
    client.post("/auth/register", json={
        "email": email,
        "password": "test-password",
        "display_name": "Prueba",
    })
    login = client.post("/auth/login", json={
        "email": email,
        "password": "test-password",
        "device_type": "android",
    })
    assert login.status_code == 200
    token = login.json()["token"]
    response = client.post(
        "/ask",
        headers={"Authorization": f"Bearer {token}"},
        json={
            "text": "Hola Gemar",
            "device_type": "android",
            "context_items": [],
        },
    )
    assert response.status_code == 200
    assert "speech" in response.json()
