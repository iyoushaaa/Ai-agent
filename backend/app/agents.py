import json
import os
import re
from typing import Any, Dict, List, Optional

try:
    from google import genai
except ImportError:
    genai = None

from .storage import HybridMemoryStore

PROFILES = {
    "MemoryAgent": "Tracks durable user facts, exam updates, and preferences accurately.",
    "PlannerAgent": "Organizes timetables, study blocks, and reminders clearly.",
    "StudyCoachAgent": "Explains technical concepts concisely and quizzes constructively.",
    "DraftHelperAgent": "Drafts concise, practical messages and notes.",
    "DeviceRelayAgent": "Maps explicit device commands into safe structured intents.",
}


def classify_memory_category(text: str) -> Optional[str]:
    low = text.strip().lower()
    triggers = ("remember", "note that", "save this", "don't forget", "dont forget", "postponed", "rescheduled")
    if not any(t in low for t in triggers):
        return None
    if any(w in low for w in ("exam", "test", "quiz", "paper", "semester")):
        return "exam"
    if any(w in low for w in ("class", "lecture", "timetable", "schedule", "tomorrow")):
        return "timetable"
    if any(w in low for w in ("prefer", "always", "never", "like to")):
        return "preference"
    return "note"


def detect_device_action(text: str) -> Optional[Dict[str, Any]]:
    low = text.strip().lower()
    timer_match = re.search(r"timer\s+(?:for\s+)?(\d+)\s*(minute|min|minutes|second|sec|seconds)", low)
    if timer_match:
        qty = int(timer_match.group(1))
        unit = timer_match.group(2)
        secs = qty * 60 if unit.startswith("m") else qty
        return {"type": "set_timer", "seconds": secs, "label": "Ewana Timer"}

    if "open " in low:
        target = low.split("open ", 1)[1].strip(" .!?")
        app_map = {
            "youtube": "com.google.android.youtube",
            "chrome": "com.android.chrome",
            "calculator": "com.google.android.calculator",
            "camera": "android.media.action.IMAGE_CAPTURE",
            "settings": "android.settings.SETTINGS",
            "whatsapp": "com.whatsapp",
        }
        if target in app_map:
            return {"type": "open_app", "target": target, "value": app_map[target]}
    return None


class EwanaOrchestrator:
    def __init__(self, store: HybridMemoryStore) -> None:
        self.store = store
        self.api_key = (os.getenv("GEMINI_API_KEY") or "").strip()
        self.model = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite").strip()
        self.client = genai.Client(api_key=self.api_key) if (genai and self.api_key) else None

    def _pick_profile(self, msg: str) -> str:
        low = msg.lower()
        if any(k in low for k in ("remember", "postponed", "forgot", "saved")):
            return "MemoryAgent"
        if any(k in low for k in ("schedule", "timetable", "plan", "remind")):
            return "PlannerAgent"
        if any(k in low for k in ("timer", "open ")):
            return "DeviceRelayAgent"
        if any(k in low for k in ("draft", "message", "email", "write")):
            return "DraftHelperAgent"
        return "StudyCoachAgent"

    def respond(self, message: str, in_call: bool = False, screen_context: str = "") -> Dict[str, Any]:
        clean = message.strip()
        profile = self._pick_profile(clean)
        action = detect_device_action(clean)

        saved_mem = None
        mem_cat = classify_memory_category(clean)
        if mem_cat:
            try:
                saved_mem = self.store.add_memory(mem_cat, clean)
                print("[Memory Save]", saved_mem, flush=True)
            except Exception as exc:
                print("[Memory Save Error]", exc, flush=True)

        recent = self.store.search_memories(clean, limit=6)
        mem_lines = ["- [" + str(m.get("category", "general")) + "] " + str(m.get("content", "")) for m in recent]
        mem_block = "\n".join(mem_lines) if mem_lines else "(none saved yet)"

        mode = "SILENT_TEXT_BUBBLE" if in_call else "VOICE_AND_TEXT"
        screen_part = screen_context[:1800] if screen_context else "(no screen captured)"

        prompt_parts: List[str] = [
            "You are Ewana, a concise, honest, user-controlled personal assistant.",
            "Active profile: " + profile + " — " + PROFILES[profile],
            "Delivery mode: " + mode + (". Keep reply short for silent reading." if in_call else "."),
            "Relevant saved memories:\n" + mem_block,
            "On-demand screen text:\n" + screen_part,
            "User message: " + clean,
        ]
        if saved_mem:
            prompt_parts.append("Note: This message was stored in " + str(saved_mem.get("storage", "memory")) + ".")
        if action:
            prompt_parts.append("Detected device action JSON: " + json.dumps(action))

        full_prompt = "\n\n".join(prompt_parts)
        reply = "Backend AI key is missing. Add GEMINI_API_KEY in Render."

        if self.client:
            try:
                res = self.client.models.generate_content(model=self.model, contents=full_prompt)
                reply = (res.text or "Done.").strip()
            except Exception as exc:
                print("[Gemini Error]", exc, flush=True)
                reply = "AI service error: " + str(exc)

        return {
            "reply": reply,
            "agent": profile,
            "delivery_mode": mode,
            "memory_saved": saved_mem,
            "action": action,
        }
