# Ewana 3-Agent Team Pack (`ResearchAgent` · `BuilderAgent` · `ReviewerAgent`)

Adds a bounded, transparent 3-agent workflow to Ewana that:
1. **`ResearchAgent`** searches live public GitHub repositories (`api.github.com/search/repositories`) and evaluates useful libraries/patterns.
2. **`BuilderAgent`** turns those findings into a concrete implementation plan/code draft for Ewana.
3. **`ReviewerAgent`** audits the draft for bugs, security risks, and Render/Android limits, returning a final checklist for **your approval**.

## Quick Integration in `backend/app/main.py`
1. Unzip over `~/Ai-agent` so `backend/app/multi_agent.py` is added.
2. At the top of `backend/app/main.py`, import and initialize:
   ```python
   from .multi_agent import ThreeAgentTeam
   team = ThreeAgentTeam()
   ```
3. Add this endpoint:
   ```python
   class TeamRequest(BaseModel):
       goal: str
       github_query: str = ""

   @app.post("/api/team/run")
   def run_three_agents(req: TeamRequest, x_device_secret: str = Header(default="")) -> Dict[str, Any]:
       verify_secret(x_device_secret)
       return team.run_team(req.goal, req.github_query)
   ```
4. Commit & push to `main` — Render redeploys automatically.

## Note on External Apps & Other AIs
- Public GitHub search works immediately with zero extra setup.
- Connecting additional AI providers (e.g., OpenAI/Anthropic) requires adding your own API keys in Render Environment Variables (`OPENAI_API_KEY`, `ANTHROPIC_API_KEY`).
- All three agents run strictly on-demand and stop after one reviewed pass (so they never burn API quota endlessly or modify live code without your approval).
