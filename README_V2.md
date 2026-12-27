# Ewana Full v2 — Complete Unified Baseline

## What's Inside
- **Cloud Backend (`backend/`):**
  - Auto-memory extraction with smart categories (`exam`, `timetable`, `preference`, `note`) + loud Supabase logging (`flush=True`).
  - Hybrid Supabase `pgvector` + local fallback (`storage.py`), supports both legacy `eyJ...` `service_role` and `sb_secret_` keys, plus memory delete API.
  - Safe device action detection (`set_timer`, `open_app`).
  - Cross-phone WebSocket sync (`/ws/device/{device_id}`).
  - PR-only self-upgrade module (`upgrader.py`) with `EWANA_AUTO_UPGRADE=false` kill switch (never writes directly to `main`).
  - SQL migration (`backend/database/001_cloud_memory.sql`) includes `GRANT ... TO service_role`.
- **Android App (`android-app/`):**
  - Animated floating blue orb: idle breathing glow, listening/thinking/speaking/call color & pulse states, magnetic edge snapping, haptic feedback, and spring panel expand/collapse.
  - `MainActivity.kt` v2 Control Hub: live `/health` status badge, memory search/viewer/delete, Accessibility shortcut, and `RECORD_AUDIO` prompt.
  - `Mic` voice input + on-demand `Screen` capture + auto-silent call switching + safe timer/app intents.
- **CI/CD (`.github/workflows/build-apk.yml`):**
  - Checks Python backend syntax and builds `app-debug.apk` with Gradle 8.7 / JDK 17.

## Deploy From Termux
```bash
cd ~/Ai-agent
git pull origin main
unzip -o ~/storage/downloads/ewana_full_v2.zip -d .
git add .
git commit -m "Ewana v2: animations, memory hub, actions, WebSocket sync, PR upgrader"
git push origin main
```

## Optional Env Vars on Render (Only for PR-Based Upgrader Later)
- `EWANA_AUTO_UPGRADE=false` (set to `true` only when you want PRs created)
- `GITHUB_REPO=iyoushaaa/Ai-agent`
- `GITHUB_BASE_BRANCH=main`
- `GITHUB_TOKEN` (keep private — never commit or share in chat)
