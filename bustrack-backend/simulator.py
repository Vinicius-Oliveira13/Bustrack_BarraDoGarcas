import asyncio
import json
import websockets
import time

# Caminho da rota
ROUTE_FILE = "data/routes.geojson"

async def simulate():
    # Lê o arquivo de rota
    with open(ROUTE_FILE, "r", encoding="utf-8") as f:
        data = json.load(f)
    coords = data["features"][0]["geometry"]["coordinates"]

    # Configuração do ônibus
    bus = {
        "id": 1,
        "route": "Urbana",
    }

    uri = "ws://127.0.0.1:8000/positions"
    print("Conectando ao servidor...")

    try:
        async with websockets.connect(uri, ping_interval=None) as ws:
            print("Conectado! Iniciando percurso...\n")

            # percorre os pontos da rota
            for idx, (lon, lat) in enumerate(coords):
                bus["lon"] = lon
                bus["lat"] = lat
                bus["seq"] = idx
                bus["timestamp"] = time.time()

                msg = json.dumps(bus)
                await ws.send(msg)
                print(f"🚌  Enviado ponto {idx+1}/{len(coords)}: {lat:.6f}, {lon:.6f}")
                
                # Espera 2 segundos entre pontos (ajuste para a duração da simulação)
                await asyncio.sleep(2)

            print("\nPercurso finalizado ✅")

    except Exception as e:
        print("Erro:", e)

asyncio.run(simulate())
