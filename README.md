# Ewana — Personal Productivity & Study Assistant (Cloud Backend + Android App)

A grounded, modular personal assistant system designed to help manage your daily timetable, study sessions, notes, and cross-device reminders across two Android phones you own.

## What's Included
1. **`backend/` (Python FastAPI + Gemini API + Cloud Memory + Multi-Device WebSocket Sync)**
   - **5 Modular Specialist Routers**:
     - `MemoryAgent`: Saves and retrieves structured notes/preferences in cloud PostgreSQL (`pgvector`/Supabase) or local JSON fallback.
     - `PlannerAgent`: Creates and updates daily timetables and reminders.
     - `StudyCoachAgent`: Explains concepts, quizzes you, and breaks down study goals.
     - `DraftHelperAgent`: Helps proofread or draft messages/notes you paste in.
     - `DeviceRelayAgent`: Syncs notifications, clipboard text, and reminders between your paired devices over WebSocket.
2. **`android-app/` (Kotlin Android App)**
   - **Floating Blue Orb Overlay** (`SYSTEM_ALERT_WINDOW`) with expandable chat bubble.
   - **Automatic Call-Aware Silent Mode**: Detects active phone/VoIP calls (`AudioManager.MODE_IN_CALL` / `MODE_IN_COMMUNICATION`) and automatically mutes TTS voice output, showing responses strictly as silent text in the floating bubble.
   - **Device Sync**: Connects to your FastAPI backend via REST & WebSocket so both of your phones share the same cloud memory and timetable.
3. **`.github/workflows/build-apk.yml` (PC-Free Cloud APK Builder)**
   - Push this repo to GitHub and GitHub Actions automatically compiles `app-debug.apk` in the cloud so you can download and install it directly on your Android phones.

## Quick Deployment (No PC Needed)
1. **Deploy Backend (Free Tier on Render or Railway)**:
   - Upload this repository to GitHub.
   - Create a new **Web Service** on Render pointing to `backend/`, build command `pip install -r requirements.txt`, start command `uvicorn app.main:app --host 0.0.0.0 --port $PORT`.
   - Set environment variables: `GEMINI_API_KEY`, `DEVICE_SHARED_SECRET`, and optionally `DATABASE_URL` (Supabase PostgreSQL).
2. **Build Android APK on GitHub**:
   - Open the **Actions** tab in your GitHub repository → run **Build Ewana Android APK** → download the `ewana-debug-apk` artifact and install on both phones.
   - Inside the app, enter your backend URL and `DEVICE_SHARED_SECRET`, then grant Overlay & Microphone permissions.
