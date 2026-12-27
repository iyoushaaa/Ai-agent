import os
from typing import Dict
from dotenv import load_dotenv
from fastapi import FastAPI, Header, HTTPException, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel

from .agents import EwanaOrchestrator
from .storage import CloudHybridStore

load_dotenv()

SHARED_SECRET = os.getenv("DEVICE_SHARED_SECRET", "dev_secret_change_me")
app = FastAPI(title="Ewana Personal Assistant Cloud Brain")
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["*"], allow_headers=["*"])

store = CloudHybridStore()
orchestrator = EwanaOrchestrator(store)
connected_devices: Dict[str, WebSocket] = {}


def verify_secret(x_device_secret: str = Header(default="")) -> None:
    if SHARED_SECRET and x_device_secret != SHARED_SECRET:
        raise HTTPException(status_code=401, detail="Invalid device secret.")


class ChatRequest(BaseModel):
    message: str
    in_call: bool = False
    screen_context: str = ""


class MemoryCreate(BaseModel):
    category: str = "general"
    content: str


class TimetableCreate(BaseModel):
    title: str
    start_time: str
    end_time: str
    notes: str = ""


@app.get("/health")
def health():
    return {
        "status": "ok",
        "assistant": "Ewana",
        "connected_devices": list(connected_devices.keys()),
        "ai_connected": orchestrator.client is not None,
    }


@app.post("/api/chat")
def chat(req: ChatRequest, x_device_secret: str = Header(default="")):
    verify_secret(x_device_secret)
    lower = req.message.strip().lower()
    if any(k in lower for k in ("remember", "note that", "save this", "don't forget", "postponed", "rescheduled")):
        try:
            saved = store.add_memory("general", req.message.strip())
            print("[Memory Save]", saved, flush=True)
        except Exception as e:
            print("[Memory Save Error]", e, flush=True)
    return orchestrator.respond(req.message, in_call=req.in_call, screen_context=req.screen_context)



@app.get("/api/memories")
def list_memories(q: str = "", x_device_secret: str = Header(default="")):
    verify_secret(x_device_secret)
    return {"memories": store.search_memories(q, limit=25)}


@app.post("/api/memories")
def create_memory(req: MemoryCreate, x_device_secret: str = Header(default="")):
    verify_secret(x_device_secret)
    return store.add_memory(req.category, req.content)


@app.get("/api/timetable")
def get_timetable(x_device_secret: str = Header(default="")):
    verify_secret(x_device_secret)
    return {"items": store.list_timetable()}


@app.post("/api/timetable")
def add_timetable(req: TimetableCreate, x_device_secret: str = Header(default="")):
    verify_secret(x_device_secret)
    return store.add_timetable_item(req.title, req.start_time, req.end_time, req.notes)


@app.websocket("/ws/device/{device_id}")
async def device_sync_socket(ws: WebSocket, device_id: str, secret: str = ""):
    if SHARED_SECRET and secret != SHARED_SECRET:
        await ws.close(code=1008)
        return
    await ws.accept()
    connected_devices[device_id] = ws
    try:
        while True:
            payload = await ws.receive_json()
            target = payload.get("target_device")
            if target and target in connected_devices:
                await connected_devices[target].send_json({"from_device": device_id, **payload})
            else:
                for did, peer in list(connected_devices.items()):
                    if did != device_id:
                        await peer.send_json({"from_device": device_id, **payload})
    except WebSocketDisconnect:
        connected_devices.pop(device_id, None)
