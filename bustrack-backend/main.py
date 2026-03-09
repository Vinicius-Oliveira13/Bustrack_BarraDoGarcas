from fastapi import FastAPI, WebSocket
from fastapi.responses import HTMLResponse
from fastapi.staticfiles import StaticFiles
from fastapi.middleware.cors import CORSMiddleware
from contextlib import asynccontextmanager
import json
import asyncio
from typing import Dict, Any, List
from fastapi import Header, HTTPException
from pydantic import BaseModel
import base64
import hmac
import hashlib
import time


# ===================== Helpers =====================

def load_geojson(path: str) -> dict:
    with open(path, "r", encoding="utf-8") as f:
        return json.load(f)

def extract_route_coords(geojson: dict) -> list:
    """
    Extrai uma lista de pontos [lon, lat] de um GeoJSON:
    - LineString: coordinates = [[lon,lat],...]
    - MultiLineString: coordinates = [[[lon,lat],...], ...] (pega a primeira linha)
    """
    features = geojson.get("features", [])
    if not features:
        return []

    geom = features[0].get("geometry", {})
    gtype = geom.get("type")
    coords = geom.get("coordinates", [])

    if gtype == "LineString":
        return coords
    if gtype == "MultiLineString" and coords:
        return coords[0]
    return []


# ===================== Data =====================

ROUTE_1 = load_geojson("data/route1.geojson")
ROUTE_2 = load_geojson("data/route2.geojson")

ROUTES = {
    1: ROUTE_1,
    2: ROUTE_2,
}

# estado atual dos ônibus
BUS_STATE: Dict[int, Dict[str, Any]] = {
    1: {"busId": 1, "lat": -15.88, "lon": -52.30, "timestamp": 0, "routeId": 1},
    2: {"busId": 2, "lat": -15.88, "lon": -52.30, "timestamp": 0, "routeId": 2},
}

state_lock = asyncio.Lock()

# websockets conectados
connections = set()

# ===================== Simulator =====================

async def simulate_bus(bus_id: int, route_id: int, total_seconds: int):
    route_geo = ROUTES[route_id]
    coords = extract_route_coords(route_geo)

    if len(coords) < 2:
        print(f"[SIM] Rota {route_id} inválida/vazia")
        return

    step_seconds = total_seconds / (len(coords) - 1)

    i = 0
    while True:
        lon, lat = coords[i]

        async with state_lock:
            BUS_STATE[bus_id] = {
                "busId": bus_id,
                "routeId": route_id,
                "lat": float(lat),
                "lon": float(lon),
                "timestamp": int(asyncio.get_event_loop().time() * 1000),
            }

        # (Opcional) broadcast para websocket
        msg = json.dumps({"type": "bus_position", "data": BUS_STATE[bus_id]})
        for conn in list(connections):
            try:
                await conn.send_text(msg)
            except:
                connections.discard(conn)

        await asyncio.sleep(step_seconds)

        if not hasattr(simulate_bus, '_direction'):
            direction = 1
        else:
            direction = simulate_bus._direction

        i += direction
        if i >= len(coords) - 1:
            direction = -1
        elif i <= 0:
            direction = 1


# ===================== FastAPI App (lifespan) =====================

@asynccontextmanager
async def lifespan(app: FastAPI):
    # bus 1: urbano (1h)
    t1 = asyncio.create_task(simulate_bus(bus_id=1, route_id=1, total_seconds=60 * 30))
    # bus 2: intermunicipal (2h) -> ajuste como quiser
    t2 = asyncio.create_task(simulate_bus(bus_id=2, route_id=2, total_seconds=60 * 30))

    try:
        yield
    finally:
        for t in (t1, t2):
            t.cancel()
        for t in (t1, t2):
            try:
                await t
            except asyncio.CancelledError:
                pass


app = FastAPI(lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


# ===================== Endpoints =====================

@app.get("/")
def root():
    return {"msg": "BusTrack Backend ativo"}

@app.get("/routes")
def get_routes(authorization: str | None = Header(default=None)):
    verify_token(authorization)
    return ROUTES

@app.get("/buses/positions")
async def get_buses_positions(authorization: str | None = Header(default=None)):
    verify_token(authorization)
    async with state_lock:
        return [BUS_STATE[k] for k in sorted(BUS_STATE.keys())]


@app.websocket("/positions")
async def websocket_endpoint(websocket: WebSocket):
    await websocket.accept()
    connections.add(websocket)
    try:
        while True:
            try:
                data = await asyncio.wait_for(websocket.receive_text(), timeout=30.0)
            except asyncio.TimeoutError:
                await websocket.send_text(json.dumps({"type": "ping"}))
                continue

            # retransmite para todos
            for conn in list(connections):
                try:
                    await conn.send_text(data)
                except:
                    connections.discard(conn)
    except Exception as e:
        print(f"WebSocket encerrado: {e}")
        connections.discard(websocket)


# dashboard estático (opcional)
app.mount("/static", StaticFiles(directory="static"), name="static")

@app.get("/dashboard", response_class=HTMLResponse)
def dashboard():
    with open("static/dashboard.html", "r", encoding="utf-8") as f:
        return HTMLResponse(f.read())



# ===================== Login =====================

SECRET = "CHANGE_ME_TO_SOMETHING_RANDOM_32+CHARS"


class LoginIn(BaseModel):
    username: str
    password: str


def make_token(username: str) -> str:
    ts = int(time.time())
    payload = f"{username}:{ts}"
    sig = hmac.new(SECRET.encode(), payload.encode(), hashlib.sha256).hexdigest()
    raw = f"{payload}:{sig}".encode()
    return base64.urlsafe_b64encode(raw).decode()


def verify_token(auth: str | None) -> str:
    if not auth or not auth.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Missing token")

    token = auth.removeprefix("Bearer ").strip()
    try:
        raw = base64.urlsafe_b64decode(token.encode()).decode()
        username, ts, sig = raw.split(":", 2)
        payload = f"{username}:{ts}"
        expected = hmac.new(SECRET.encode(), payload.encode(), hashlib.sha256).hexdigest()
        if not hmac.compare_digest(expected, sig):
            raise HTTPException(status_code=401, detail="Invalid token")

        # expira em 7 dias
        if int(time.time()) - int(ts) > 7 * 24 * 60 * 60:
            raise HTTPException(status_code=401, detail="Token expired")

        return username
    except Exception:
        raise HTTPException(status_code=401, detail="Invalid token")


@app.post("/login")
def login(body: LoginIn):
    
    USERS = {
        "aluno": "1234",
        "motorista": "1234",
        "google_user": "google_pass"
    }

    user_ok = body.username.strip() in USERS
    pass_ok = USERS.get(body.username.strip()) == body.password
    
    if not (user_ok and pass_ok):
        raise HTTPException(status_code=401, detail="Invalid credentials")

    token = make_token(body.username.strip())
    return {"token": token, "username": body.username.strip()}
