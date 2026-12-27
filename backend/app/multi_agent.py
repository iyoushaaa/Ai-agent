import json
import os
import urllib.parse
import urllib.request
from typing import Any, Dict, List

try:
    from google import genai
except ImportError:
    genai = None


def search_github_repos(query: str, limit: int = 5) -> List[Dict[str, Any]]:
    """Searches public GitHub repositories with no token required (rate-limited)."""
    q = urllib.parse.quote((query or "").strip())
    if not q:
        return []
    url = "https://api.github.com/search/repositories?q=" + q + "&sort=stars&order=desc&per_page=" + str(limit)
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "Ewana-MultiAgent",
    }
    gh_token = (os.getenv("GITHUB_TOKEN") or "").strip()
    if gh_token:
        headers["Authorization"] = "Bearer " + gh_token
    try:
        req = urllib.request.Request(url, headers=headers, method="GET")
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            items = data.get("items", [])
            return [
                {
                    "name": i.get("full_name"),
                    "stars": i.get("stargazers_count"),
                    "language": i.get("language"),
                    "description": (i.get("description") or "")[:180],
                    "url": i.get("html_url"),
                }
                for i in items
            ]
    except Exception as exc:
        print("[GitHub Search Error]", exc, flush=True)
        return []


class ThreeAgentTeam:
    """Three distinct, bounded specialist agents with full human-visible trace logs."""

    def __init__(self) -> None:
        self.gemini_key = (os.getenv("GEMINI_API_KEY") or "").strip()
        self.gemini_model = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite").strip()
        self.client = genai.Client(api_key=self.gemini_key) if (genai and self.gemini_key) else None

    def _call_llm(self, role: str, system_rules: str, user_prompt: str) -> str:
        full = "Role: " + role + "\nGuidelines: " + system_rules + "\n\nTask:\n" + user_prompt
        if self.client:
            try:
                res = self.client.models.generate_content(model=self.gemini_model, contents=full)
                return (res.text or "(empty response)").strip()
            except Exception as exc:
                print("[" + role + " LLM Error]", exc, flush=True)
                return "LLM error for " + role + ": " + str(exc)
        return "GEMINI_API_KEY is not configured on Render."

    def run_team(self, goal: str, github_query: str = "") -> Dict[str, Any]:
        clean_goal = goal.strip()
        search_q = (github_query or clean_goal).strip()[:80]
        trace: List[Dict[str, Any]] = []

        # 1. ResearchAgent — pulls real public GitHub repos and synthesizes options
        repos = search_github_repos(search_q, limit=5)
        repo_block = json.dumps(repos, indent=2) if repos else "(no matching public repos found)"
        research_out = self._call_llm(
            "ResearchAgent",
            "Analyze the user goal and the real GitHub repos returned below. Recommend the best 2-3 reusable ideas/libraries and note real phone/Render limits honestly.",
            "Goal: " + clean_goal + "\n\nTop GitHub Repos:\n" + repo_block,
        )
        trace.append({"agent": "ResearchAgent", "repos_checked": len(repos), "output": research_out})

        # 2. BuilderAgent — drafts concrete architecture and implementation steps
        builder_out = self._call_llm(
            "BuilderAgent",
            "Using ResearchAgent's findings, design a concrete, step-by-step technical plan with exact file paths, APIs, and code structure for Ewana (FastAPI + Supabase + Kotlin Android). Never include hardcoded secrets.",
            "Goal: " + clean_goal + "\n\nResearchAgent Findings:\n" + research_out,
        )
        trace.append({"agent": "BuilderAgent", "output": builder_out})

        # 3. ReviewerAgent — checks bugs, security, quotas, and human-approval gates
        reviewer_out = self._call_llm(
            "ReviewerAgent",
            "Critically audit BuilderAgent's plan for bugs, Android OS/Render Free tier limits, security risks, and missing edge cases. Produce a crisp approved checklist for the user to review before applying changes.",
            "Goal: " + clean_goal + "\n\nBuilderAgent Plan:\n" + builder_out,
        )
        trace.append({"agent": "ReviewerAgent", "output": reviewer_out})

        print("[3-Agent Run Complete]", clean_goal[:60], "repos=", len(repos), flush=True)
        return {
            "goal": clean_goal,
            "policy": "BOUNDED_HUMAN_MONITORED",
            "github_repos": repos,
            "trace": trace,
            "final_recommendation": reviewer_out,
            "configured_providers": {
                "gemini": bool(self.gemini_key),
                "github_search": True,
                "openai_optional_key": bool((os.getenv("OPENAI_API_KEY") or "").strip()),
                "anthropic_optional_key": bool((os.getenv("ANTHROPIC_API_KEY") or "").strip()),
            },
        }
