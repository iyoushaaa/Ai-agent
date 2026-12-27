import json
import os
from typing import Any, Dict, List

from fastapi import FastAPI, Header, HTTPException, WebSocket, WebSocketDisconnect
from pydantic import BaseModel

from .agents import EwanaOrchestrator
from .storage import HybridMemoryStore
from .upgrader import PullRequestUpgrader
from .multi_agent import ThreeAgentTeam

app = FastAPI(title="Ewana Cloud Brain v2")
store = HybridMemoryStore()
orchestrator = EwanaOrchestrator(store)
upgrader = PullRequestUpgrader()
team = ThreeAgentTeam()
connected_devices: Dict[str, WebSocket] = {}


def verify_secret(provided: str) -> None:
    expected = (os.getenv("DEVICE_SHARED_SECRET") or "").strip()
    if expected and provided.strip() != expected:
        raise HTTPException(status_code=401, detail="Invalid device secret")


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


class UpgradeProposal(BaseModel):
    file_path: str
    new_content: str
    title: str
    summary: str = ""


async def broadcast_event(event: Dict[str, Any]) -> None:
    dead: List[str] = []
    text = json.dumps(event)
    for dev_id, ws in connected_devices.items():
        try:
            await ws.send_text(text)
        except Exception:
            dead.append(dev_id)
    for d in dead:
        connected_devices.pop(d, None)


@app.get("/health")
def health() -> Dict[str, Any]:
    return {
        "status": "ok",
        "assistant": "Ewana",
        "version": "2.0",
        "ai_connected": orchestrator.client is not None,
        "supabase_configured": store.cloud_ready,
        "connected_devices": list(connected_devices.keys()),
        "upgrader": upgrader.status(),
    }


@app.post("/api/chat")
async def chat(req: ChatRequest, x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    result = orchestrator.respond(req.message, in_call=req.in_call, screen_context=req.screen_context)
    if result.get("memory_saved"):
        await broadcast_event({"event": "memory_saved", "data": result["memory_saved"]})
    return result


@app.get("/api/memories")
def list_memories(q: str = "", x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    return {"memories": store.search_memories(q, limit=30)}


@app.post("/api/memories")
async def create_memory(req: MemoryCreate, x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    saved = store.add_memory(req.category, req.content)
    await broadcast_event({"event": "memory_saved", "data": saved})
    return saved


@app.delete("/api/memories/{memory_id}")
async def remove_memory(memory_id: str, x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    ok = store.delete_memory(memory_id)
    if ok:
        await broadcast_event({"event": "memory_deleted", "id": memory_id})
    return {"deleted": ok, "id": memory_id}


@app.get("/api/timetable")
def get_timetable(x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    return {"items": store.list_timetable()}


@app.post("/api/timetable")
async def add_timetable(req: TimetableCreate, x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    item = store.add_timetable(req.title, req.start_time, req.end_time, req.notes)
    await broadcast_event({"event": "timetable_added", "data": item})
    return item


@app.post("/api/upgrade/propose")
def propose_upgrade(req: UpgradeProposal, x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    return upgrader.propose_file_pr(req.file_path, req.new_content, req.title, req.summary)


@app.websocket("/ws/device/{device_id}")
async def device_socket(ws: WebSocket, device_id: str) -> None:
    await ws.accept()
    connected_devices[device_id] = ws
    try:
        while True:
            raw = await ws.receive_text()
            await broadcast_event({"event": "device_ping", "from": device_id, "payload": raw[:200]})
    except WebSocketDisconnect:
        connected_devices.pop(device_id, None)


class TeamRequest(BaseModel):
    goal: str
    github_query: str = ""

@app.post("/api/team/run")
def run_three_agents(req: TeamRequest, x_device_secret: str = Header(default="")) -> Dict[str, Any]:
    verify_secret(x_device_secret)
    return team.run_team(req.goal, req.github_query)
