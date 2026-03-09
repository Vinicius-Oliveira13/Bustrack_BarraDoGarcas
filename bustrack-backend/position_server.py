from fastapi import FastAPI, Header, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel
from typing import Dict, Any, List, Optional
import sqlite3
import json
import time
import os
import hmac
import hashlib
import base64
# ===================== Database =====================

DB_PATH = "positions.db"

def init_db():
    conn = sqlite3.connect(DB_PATH)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS position_history (
            id        INTEGER PRIMARY KEY AUTOINCREMENT,
            bus_id    INTEGER NOT NULL,
            route_id  INTEGER NOT NULL,
            lat       REAL NOT NULL,
            lon       REAL NOT NULL,
            received_at INTEGER NOT NULL
        )
    """)
    conn.commit()
    conn.close()

def save_to_db(bus_id: int, route_id: int, lat: float, lon: float):
    conn = sqlite3.connect(DB_PATH)
    conn.execute(
        "INSERT INTO position_history (bus_id, route_id, lat, lon, received_at) VALUES (?, ?, ?, ?, ?)",
        (bus_id, route_id, lat, lon, int(time.time() * 1000))
    )
    conn.commit()
    conn.close()

def get_history(bus_id: Optional[int] = None, limit: int = 100) -> list:
    conn = sqlite3.connect(DB_PATH)
    if bus_id:
        rows = conn.execute(
            "SELECT bus_id, route_id, lat, lon, received_at FROM position_history WHERE bus_id = ? ORDER BY received_at DESC LIMIT ?",
            (bus_id, limit)
        ).fetchall()
    else:
        rows = conn.execute(
            "SELECT bus_id, route_id, lat, lon, received_at FROM position_history ORDER BY received_at DESC LIMIT ?",
            (limit,)
        ).fetchall()
    conn.close()
    return [
        {"busId": r[0], "routeId": r[1], "lat": r[2], "lon": r[3], "receivedAt": r[4]}
        for r in rows
    ]

# ===================== Memória =====================

# Posição atual de cada ônibus (atualizada a cada POST do motorista)
BUS_STATE: Dict[int, Dict[str, Any]] = {}

# ===================== Auth =====================

API_KEY = "position_server_secret"

SECRET = "CHANGE_ME_TO_SOMETHING_RANDOM_32+CHARS"  # mesmo secret do main.py
DRIVER_API_KEY = "position_server_secret"

def verify_api_key(authorization: str | None):
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Missing token")

    token = authorization.removeprefix("Bearer ").strip()

    # Aceita a chave fixa do motorista
    if token == DRIVER_API_KEY:
        return

    # Aceita JWT do aluno
    try:
        raw = base64.urlsafe_b64decode(token.encode()).decode()
        username, ts, sig = raw.split(":", 2)
        payload = f"{username}:{ts}"
        expected = hmac.new(SECRET.encode(), payload.encode(), hashlib.sha256).hexdigest()
        if not hmac.compare_digest(expected, sig):
            raise HTTPException(status_code=401, detail="Invalid token")
        if int(time.time()) - int(ts) > 7 * 24 * 60 * 60:
            raise HTTPException(status_code=401, detail="Token expired")
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=401, detail="Invalid token")

# ===================== Models =====================

class BusPosition(BaseModel):
    busId: int
    routeId: int
    lat: float
    lon: float

# ===================== App =====================

app = FastAPI()

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

@app.on_event("startup")
def startup():
    init_db()
    print("Position server iniciado. Banco de dados pronto.")

# ===================== Endpoints =====================

@app.get("/")
def root():
    return {"msg": "Position Server ativo"}


# Motorista envia a localização atual
@app.post("/driver/position")
def receive_position(
    body: BusPosition,
    authorization: str | None = Header(default=None)
):
    verify_api_key(authorization)

    # Atualiza memória
    BUS_STATE[body.busId] = {
        "busId": body.busId,
        "routeId": body.routeId,
        "lat": body.lat,
        "lon": body.lon,
        "timestamp": int(time.time() * 1000)
    }

    # Persiste no SQLite
    save_to_db(body.busId, body.routeId, body.lat, body.lon)

    return {"ok": True}


# Aluno consulta a posição atual de todos os ônibus
@app.get("/buses/positions")
def get_positions(authorization: str | None = Header(default=None)):
    verify_api_key(authorization)
    return list(BUS_STATE.values())


# Histórico de posições (bônus para mostrar ao professor)
@app.get("/buses/history")
def get_position_history(
    busId: Optional[int] = None,
    limit: int = 100,
    authorization: str | None = Header(default=None)
):
    verify_api_key(authorization)
    return get_history(bus_id=busId, limit=limit)