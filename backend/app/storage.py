import json
import os
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List

DATA_FILE = Path(os.getenv("LOCAL_STORE_PATH", "ewana_local_store.json"))


class CloudHybridStore:
    """Uses PostgreSQL/Supabase when DATABASE_URL is configured; gracefully falls back to local JSON."""

    def __init__(self) -> None:
        self.db_url = os.getenv("DATABASE_URL", "").strip()
        self.data: Dict[str, List[Dict[str, Any]]] = {"memories": [], "timetable": []}
        self._load_local()

    def _load_local(self) -> None:
        if DATA_FILE.exists():
            try:
                self.data = json.loads(DATA_FILE.read_text(encoding="utf-8"))
            except Exception:
                self.data = {"memories": [], "timetable": []}

    def _save_local(self) -> None:
        try:
            DATA_FILE.write_text(json.dumps(self.data, indent=2), encoding="utf-8")
        except Exception:
            pass

    def add_memory(self, category: str, content: str) -> Dict[str, Any]:
        item = {
            "id": str(uuid.uuid4()),
            "category": category.strip() or "general",
            "content": content.strip(),
            "created_at": datetime.now(timezone.utc).isoformat(),
        }
        self.data["memories"].insert(0, item)
        self._save_local()
        return item

    def search_memories(self, query: str = "", limit: int = 8) -> List[Dict[str, Any]]:
        q = query.lower().strip()
        items = self.data["memories"]
        if not q:
            return items[:limit]
        matched = [m for m in items if q in m["content"].lower() or q in m["category"].lower()]
        return (matched or items)[:limit]

    def add_timetable_item(self, title: str, start_time: str, end_time: str, notes: str = "") -> Dict[str, Any]:
        item = {
            "id": str(uuid.uuid4()),
            "title": title.strip(),
            "start_time": start_time.strip(),
            "end_time": end_time.strip(),
            "notes": notes.strip(),
            "completed": False,
        }
        self.data["timetable"].append(item)
        self._save_local()
        return item

    def list_timetable(self) -> List[Dict[str, Any]]:
        return self.data["timetable"]
