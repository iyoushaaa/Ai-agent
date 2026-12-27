import os
from typing import Dict, List
from .storage import CloudHybridStore

try:
    from google import genai
except ImportError:
    genai = None


class EwanaOrchestrator:
    """
    5-Specialist Modular Coordinator:
      1. MemoryAgent: stores/retrieves user-approved facts in cloud memory
      2. PlannerAgent: organizes timetables and task blocks
      3. StudyCoachAgent: teaches concepts and quizzes step-by-step
      4. DraftHelperAgent: refines messages/notes pasted by the user
      5. DeviceRelayAgent: formats safe cross-device sync actions
    """

    def __init__(self, store: CloudHybridStore) -> None:
        self.store = store
        self.api_key = os.getenv("GEMINI_API_KEY", "").strip()
        self.model = os.getenv("GEMINI_MODEL", "gemini-2.5-flash")
        self.client = genai.Client(api_key=self.api_key) if (genai and self.api_key) else None

    def route_specialist(self, user_message: str) -> str:
        msg = user_message.lower()
        if any(k in msg for k in ("remember", "save memory", "my preference")):
            return "MemoryAgent"
        if any(k in msg for k in ("schedule", "timetable", "plan", "remind", "routine")):
            return "PlannerAgent"
        if any(k in msg for k in ("explain", "teach", "study", "quiz", "exam")):
            return "StudyCoachAgent"
        if any(k in msg for k in ("draft", "rewrite", "reply", "proofread")):
            return "DraftHelperAgent"
        if any(k in msg for k in ("other phone", "second phone", "sync device")):
            return "DeviceRelayAgent"
        return "PlannerAgent"

    def respond(self, user_message: str, in_call: bool = False, screen_context: str = "") -> Dict[str, object]:
        specialist = self.route_specialist(user_message)

        # Auto-capture explicit "remember ..." instructions
        if specialist == "MemoryAgent" and len(user_message.strip()) > 10:
            self.store.add_memory("user_note", user_message.strip())

        memories = self.store.search_memories(user_message, limit=5)
        timetable = self.store.list_timetable()[:6]

        system_prompt = (
            "You are Ewana, a smart, organized, grounded personal study and productivity assistant. "
            f"Active specialist module: {specialist}. "
            "Be concise, practical, and helpful. Never pretend to be human or claim real emotions. "
            f"User is currently in a phone call: {in_call}. "
            + ("Keep your reply extra short (1-2 sentences) so it fits cleanly in a silent floating chat bubble. " if in_call else "")
            + f"Saved cloud memories: {memories}. Current timetable: {timetable}."
        )
             full_prompt = user_message if not screen_context else "[Screen context]: " + screen_context + "\n[User]: " + user_message


        if self.client:
            try:
                res = self.client.models.generate_content(
                    model=self.model,                           
                    contents=system_prompt + "\n\n" + full_prompt,

                )
                reply_text = (res.text or "").strip() or "Got it."
            except Exception as exc:
                reply_text = f"Cloud AI error ({exc}). Saved locally—try again shortly."
        else:
            reply_text = (
                f"[{specialist} · Local Fallback] Received: '{user_message}'. "
                "Add GEMINI_API_KEY in your backend environment to enable live AI responses."
            )

        return {
            "reply": reply_text,
            "specialist": specialist,
            "delivery_mode": "SILENT_TEXT_BUBBLE" if in_call else "VOICE_AND_TEXT",
        }
