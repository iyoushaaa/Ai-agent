import json
import os
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

try:
    from google import genai
except ImportError:
    genai = None

STORE_FILE = Path(os.getenv("LOCAL_STORE_PATH", "ewana_local_store.json"))


class HybridMemoryStore:
    def __init__(self) -> None:
        self.url = (os.getenv("SUPABASE_URL") or "").strip().rstrip("/")
        self.key = (os.getenv("SUPABASE_KEY") or "").strip()
        self.embed_model = os.getenv("GEMINI_EMBED_MODEL", "text-embedding-004").strip()
        self.api_key = (os.getenv("GEMINI_API_KEY") or "").strip()
        self.client = genai.Client(api_key=self.api_key) if (genai and self.api_key) else None
        self._embed_warned = False
        self.local: Dict[str, List[Dict[str, Any]]] = {"memories": [], "timetable": []}
        self._load_local()

    @property
    def cloud_ready(self) -> bool:
        return bool(self.url and self.key)

    def _load_local(self) -> None:
        if STORE_FILE.exists():
            try:
                self.local = json.loads(STORE_FILE.read_text(encoding="utf-8"))
            except Exception:
                self.local = {"memories": [], "timetable": []}

    def _save_local(self) -> None:
        try:
            STORE_FILE.write_text(json.dumps(self.local, indent=2), encoding="utf-8")
        except Exception as exc:
            print("[Local Save Error]", exc, flush=True)

    def _headers(self, prefer: str = "") -> Dict[str, str]:
        hdrs = {
            "apikey": self.key,
            "Content-Type": "application/json",
        }
        # Legacy JWT service_role keys use Bearer auth; newer sb_secret_ keys use apikey header.
        if self.key.count(".") == 2:
            hdrs["Authorization"] = "Bearer " + self.key
        if prefer:
            hdrs["Prefer"] = prefer
        return hdrs

    def _req(self, method: str, endpoint: str, body: Any = None, prefer: str = "") -> Any:
        target = self.url + "/rest/v1/" + endpoint.lstrip("/")
        payload = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(target, data=payload, headers=self._headers(prefer), method=method)
        with urllib.request.urlopen(req, timeout=12) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw else None

    def _embed(self, text: str) -> Optional[List[float]]:
        if not self.client or not text.strip():
            return None
        try:
            res = self.client.models.embed_content(model=self.embed_model, contents=text.strip())
            if hasattr(res, "embeddings") and res.embeddings:
                return list(res.embeddings[0].values)
            if hasattr(res, "embedding") and res.embedding:
                return list(res.embedding.values)
        except Exception as exc:
            if not self._embed_warned:
                print("[Embed Warning]", exc, flush=True)
                self._embed_warned = True
        return None

    def _log_err(self, tag: str, exc: Exception) -> None:
        detail = exc.read().decode("utf-8", "ignore") if hasattr(exc, "read") else str(exc)
        print(tag, repr(exc), detail, flush=True)

    def add_memory(self, category: str, content: str) -> Dict[str, Any]:
        cat = (category or "general").strip() or "general"
        txt = content.strip()
        vec = self._embed(txt)
        if self.cloud_ready:
            try:
                body: Dict[str, Any] = {"category": cat, "content": txt}
                if vec and len(vec) == 768:
                    body["embedding"] = vec
                rows = self._req("POST", "memories", body, prefer="return=representation")
                if rows:
                    r = rows[0]
                    return {
                        "id": r.get("id"),
                        "category": r.get("category"),
                        "content": r.get("content"),
                        "created_at": r.get("created_at"),
                        "storage": "supabase_pgvector",
                    }
            except Exception as exc:
                self._log_err("[Supabase Write Error]", exc)
        else:
            print("[Supabase Disabled] url_set=", bool(self.url), "key_set=", bool(self.key), flush=True)

        item = {
            "id": str(uuid.uuid4()),
            "category": cat,
            "content": txt,
            "created_at": datetime.now(timezone.utc).isoformat(),
            "storage": "local_fallback",
        }
        self.local.setdefault("memories", []).insert(0, item)
        self._save_local()
        return item

    def search_memories(self, query: str = "", limit: int = 20) -> List[Dict[str, Any]]:
        q = (query or "").strip()
        if self.cloud_ready:
            try:
                if q:
                    vec = self._embed(q)
                    if vec and len(vec) == 768:
                        rows = self._req(
                            "POST",
                            "rpc/match_memories",
                            {"query_embedding": vec, "match_count": limit},
                        )
                        if rows:
                            return rows
                ep = "memories?select=id,category,content,created_at&order=created_at.desc&limit=" + str(limit)
                rows = self._req("GET", ep)
                if isinstance(rows, list):
                    if q:
                        ql = q.lower()
                        return [r for r in rows if ql in (r.get("content", "") + r.get("category", "")).lower()]
                    return rows
            except Exception as exc:
                self._log_err("[Supabase Read Error]", exc)

        items = self.local.get("memories", [])
        if q:
            ql = q.lower()
            items = [r for r in items if ql in (r.get("content", "") + r.get("category", "")).lower()]
        return items[:limit]

    def delete_memory(self, memory_id: str) -> bool:
        mid = memory_id.strip()
        if not mid:
            return False
        if self.cloud_ready:
            try:
                self._req("DELETE", "memories?id=eq." + urllib.parse.quote(mid))
                return True
            except Exception as exc:
                self._log_err("[Supabase Delete Error]", exc)
        before = len(self.local.get("memories", []))
        self.local["memories"] = [m for m in self.local.get("memories", []) if m.get("id") != mid]
        self._save_local()
        return len(self.local["memories"]) < before

    def add_timetable(self, title: str, start_time: str, end_time: str, notes: str = "") -> Dict[str, Any]:
        payload = {
            "title": title.strip(),
            "start_time": start_time.strip(),
            "end_time": end_time.strip(),
            "notes": notes.strip(),
            "completed": False,
        }
        if self.cloud_ready:
            try:
                rows = self._req("POST", "timetable_items", payload, prefer="return=representation")
                if rows:
                    return rows[0]
            except Exception as exc:
                self._log_err("[Supabase Timetable Write Error]", exc)
        local_item = {"id": str(uuid.uuid4()), **payload, "created_at": datetime.now(timezone.utc).isoformat()}
        self.local.setdefault("timetable", []).insert(0, local_item)
        self._save_local()
        return local_item

    def list_timetable(self) -> List[Dict[str, Any]]:
        if self.cloud_ready:
            try:
                rows = self._req("GET", "timetable_items?select=*&order=created_at.desc&limit=50")
                if isinstance(rows, list):
                    return rows
            except Exception as exc:
                self._log_err("[Supabase Timetable Read Error]", exc)
        return self.local.get("timetable", [])
