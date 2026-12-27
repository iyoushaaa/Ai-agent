import json
import os
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

try:
    from google import genai
except ImportError:
    genai = None

DATA_FILE = Path(os.getenv("LOCAL_STORE_PATH", "ewana_local_store.json"))


class CloudHybridStore:
    """Persistent Supabase + pgvector semantic store with graceful local JSON fallback."""

    def __init__(self) -> None:
        self.supabase_url = os.getenv("SUPABASE_URL", "").strip().rstrip("/")
        self.supabase_key = os.getenv("SUPABASE_KEY", "").strip()
        self.api_key = os.getenv("GEMINI_API_KEY", "").strip()
        self.embed_model = os.getenv("GEMINI_EMBED_MODEL", "text-embedding-004")
        self.client = genai.Client(api_key=self.api_key) if (genai and self.api_key) else None
        self.data: Dict[str, List[Dict[str, Any]]] = {"memories": [], "timetable": []}
        self._load_local()

    @property
    def cloud_enabled(self) -> bool:
        return bool(self.supabase_url and self.supabase_key)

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

    def _supabase_req(self, method: str, path: str, body: Any = None, prefer: str = "") -> Any:
        url = self.supabase_url + "/rest/v1/" + path.lstrip("/")
        headers = {
            "apikey": self.supabase_key,
            "Authorization": "Bearer " + self.supabase_key,
            "Content-Type": "application/json",
        }
        if prefer:
            headers["Prefer"] = prefer
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        with urllib.request.urlopen(req, timeout=12) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw else None

    def _embed(self, text: str) -> Optional[List[float]]:
        if not self.client or not text.strip():
            return None
        try:
            res = self.client.models.embed_content(
                model=self.embed_model,
                contents=text.strip(),
            )
            if hasattr(res, "embeddings") and res.embeddings:
                return list(res.embeddings[0].values)
            if hasattr(res, "embedding") and res.embedding:
                return list(res.embedding.values)
        except Exception:
            return None
        return None

    def add_memory(self, category: str, content: str) -> Dict[str, Any]:
        clean_cat = category.strip() or "general"
        clean_content = content.strip()
        embedding = self._embed(clean_content)

        if self.cloud_enabled:
            try:
                payload: Dict[str, Any] = {"category": clean_cat, "content": clean_content}
                if embedding:
                    payload["embedding"] = embedding
                rows = self._supabase_req("POST", "memories", payload, prefer="return=representation")
                if rows:
                    row = rows[0]
                    return {
                        "id": row.get("id"),
                        "category": row.get("category"),
                        "content": row.get("content"),
                        "created_at": row.get("created_at"),
                        "storage": "supabase_pgvector",
                    }
            except Exception as e:
                         detail = e.read().decode("utf-8", "ignore") if hasattr(e, "read") else str(e)
                         print("[Supabase Error]", repr(e), detail, flush=True)
        else:
              print("[Supabase Disabled] url_set=", bool(self.supabase_url), "key_set=", bool(self.supabase_key), flush=True)

        item = {
            "id": str(uuid.uuid4()),
            "category": clean_cat,
            "content": clean_content,
            "created_at": datetime.now(timezone.utc).isoformat(),
            "storage": "local_fallback",
        }
        self.data["memories"].insert(0, item)
        self._save_local()
        return item

    def search_memories(self, query: str = "", limit: int = 6) -> List[Dict[str, Any]]:
        q = query.strip()
        if self.cloud_enabled:
            try:
                if q:
                    vec = self._embed(q)
                    if vec:
                        rows = self._supabase_req(
                            "POST",
                            "rpc/match_memories",
                            {"query_embedding": vec, "match_count": limit},
                        )
                        if rows:
                            return rows
                return self._supabase_req(
                    "GET",
                    "memories?select=id,category,content,created_at&order=created_at.desc&limit=" + str(limit),
                ) or []
            except Exception:
                pass

        items = self.data["memories"]
        if not q:
            return items[:limit]
        ql = q.lower()
        matched = [m for m in items if ql in m["content"].lower() or ql in m["category"].lower()]
        return (matched or items)[:limit]

    def add_timetable_item(self, title: str, start_time: str, end_time: str, notes: str = "") -> Dict[str, Any]:
        payload = {
            "title": title.strip(),
            "start_time": start_time.strip(),
            "end_time": end_time.strip(),
            "notes": notes.strip(),
            "completed": False,
        }
        if self.cloud_enabled:
            try:
                rows = self._supabase_req("POST", "timetable_items", payload, prefer="return=representation")
                if rows:
                    return rows[0]
            except Exception:
                pass

        item = {"id": str(uuid.uuid4()), **payload}
        self.data["timetable"].append(item)
        self._save_local()
        return item

    def list_timetable(self) -> List[Dict[str, Any]]:
        if self.cloud_enabled:
            try:
                return self._supabase_req("GET", "timetable_items?select=*&order=created_at.asc") or []
            except Exception:
                pass
        return self.data["timetable"]
