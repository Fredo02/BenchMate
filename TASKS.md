Follow **Spec-Driven Development**: complete one task at a time, build and verify it, check off the box, and commit to Git before moving to the next task. Develop Variant A (`v1.0`) first on `main`, then build Variant B (`v2.0`) on a dedicated branch `serial-bridge`.

\-------------------------------------------------------------------------------- 

## Milestone 0 — Setup, Repo &amp; Knowledge Base

* [x] Verify Google Cloud account (`benchmate-518623`, $50 credits), enable Cloud Run &amp; Artifact Registry APIs, create `benchmate-repo` in `europe-west1`.
* [x] Verify Firebase project linked to `benchmate-518623` (Blaze plan) and create Realtime Database in `europe-west1`.
* [x] Validate Galaxy S24 (`SM-S921B`, Android 17) sensors empirically via Phyphox (discard Proximity, select Ambient Light `STK33F11`).
* [x] Verify Windows USB &amp; ADB drivers for Galaxy S24 and install Android Studio (SDK API 37).
* [x] Create root folder `C:\dev\BenchMate`, initialize Git repo, add `.gitignore`, and place `SPEC.md`, `TASKS.md`, `AGENTS.md`, and `PROJECT_BLUEPRINT.md` in root.
* [x] Configure Windows Firewall inbound rule for TCP port `8080` (`BenchMate Edge 8080`) and cap Docker Desktop memory to 4–5 GB.
* [x] Collect 4–5 Knowledge Base PDFs into `edge-service/manuals/` (ATmega2560 datasheet, Arduino Mega 2560 pinout/schematic, plus 2–3 household device manuals).

## Milestone 1 — Edge Service Container &amp; Cloud Run Mirror (Tier 2 &amp; Tier 3)

* [x] Scaffold `edge-service/` (`requirements.txt`, `rag_engine.py`, `llm_engine.py`, `app.py`, `Dockerfile`).
* [ ] Implement PDF ingestion &amp; FAISS vector index (`PyMuPDF` \+ `fastembed` ONNX) with page metadata and unit tests.
* [ ] Implement local CPU LLM wrapper (`llama-cpp-python` \+ quantized 1B–1.5B GGUF model) and confidence routing logic (`confidence &gt;= tau` → `EDGE_RAG`, else `CLOUD_ESCALATION`).
* [ ] Implement FastAPI endpoints (`GET /health`, `POST /api/v1/query`, `POST /api/v1/hardware`) with detailed `timings_ms` instrumentation.
* [ ] Build and run Docker container locally on Windows Docker Desktop; verify `/health` and `/docs` from both `localhost:8080` and Galaxy S24 over LAN/hotspot.
* [ ] Push Docker image to `europe-west1-docker.pkg.dev/benchmate-518623/benchmate-repo/edge-service` and deploy to Google Cloud Run (`europe-west1`); verify HTTPS endpoint.
* [ ] Tag/commit milestone `edge-cloud-v1`.

## Milestone 2 — Android Mobile App (Tier 1, Variant A — `v1.0`)

* [ ] Create Kotlin + Jetpack Compose Android project in `C:\dev\BenchMate\android` (`com.benchmate.app`, `minSdk = 35`, `targetSdk = 37`, `compileSdk = 37`).
* [ ] Connect app to Firebase (`benchmate-518623`) via Firebase Assistant: add `google-services.json`, enable Firebase Authentication, Realtime Database, and Firebase AI Logic (*Gemini Developer API*).
* [ ] Configure `network_security_config.xml` and permissions (`CAMERA`, `RECORD_AUDIO`, `INTERNET`, local network access for Android 17).
* [ ] Implement pure-Kotlin domain models (`BenchQuery`, `BenchResponse`, `ActiveContext`, `RepairLogEntry`, `LightTriggerConfig`) and unit tests (JUnit).
* [ ] Implement `LightTriggerRepository` (`Sensor.TYPE_LIGHT` rolling baseline + relative drop detector + debounce + cooldown) and unit tests for the trigger algorithm.
* [ ] Implement CameraX (`Preview`, `ImageAnalysis`, `ImageCapture`), OpenCV Laplacian variance blur filter, and ML Kit Text Recognition (OCR) pipeline.
* [ ] Implement Voice I/O (`SpeechRecognizer` \+ `TextToSpeech`) and text fallback input.
* [ ] Implement `BenchRepository` with `EdgeApiDataSource`, `CloudRunDataSource`, `FirebaseAiDataSource` (escalation fallback), and `FirebaseDbDataSource` (Repair Log &amp; Inventory with offline persistence).
* [ ] Build Compose UI screens (MVVM + `StateFlow`): `BenchScreen` (camera preview, focus indicator, Active Context banner, Scan &amp; Ask button, response card with latency breakdown), `HistoryScreen` (Repair Log &amp; Inventory), and `SettingsScreen` (Edge IP, Cloud URL, `tau`, mode selector).
* [ ] Verify full end-to-end Variant A workflow on physical Galaxy S24 (including offline LAN test with mobile data turned off) and tag release **v1.0**.

## Milestone 3 — Variant B: Live Arduino Mega 2560 Serial Bridge (`v2.0`)

* [ ] Create Git branch `serial-bridge`.
* [ ] Write and flash `arduino-firmware/benchmate_mega.ino` onto Arduino Mega 2560 (`STATUS`, `BLINK