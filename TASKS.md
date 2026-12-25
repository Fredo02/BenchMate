# BenchMate — Implementation Plan & Progress Tracker

Follow **Spec-Driven Development**: complete one task at a time, build and verify it, check off the box, and commit to Git before moving to the next task. Develop Variant A (v1.0) first on `main`, then build Variant B (v2.0) on a dedicated branch `serial-bridge`.

---

## Milestone 0 — Setup, Repo & Knowledge Base ✅
* [x] Verify Google Cloud account (`benchmate-518623`, $50 credits), enable Cloud Run & Artifact Registry APIs, create `benchmate-repo` in `europe-west1`.
* [x] Verify Firebase project linked to `benchmate-518623` (Blaze plan) and create Realtime Database in `europe-west1`.
* [x] Validate Galaxy S24 (`SM-S921B`, Android 17) sensors empirically via Phyphox (discard Proximity, select Ambient Light `STK33F11`).
* [x] Verify Windows USB & ADB drivers for Galaxy S24 and install Android Studio (SDK API 37).
* [x] Create root folder `C:\dev\BenchMate`, initialize Git repo, add `.gitignore`, and place `SPEC.md`, `TASKS.md`, `AGENTS.md`, and `PROJECT_BLUEPRINT.md` in root.
* [x] Configure Windows Firewall inbound rule for TCP port 8080 (`BenchMate Edge 8080`) and cap Docker Desktop memory to 4–5 GB.
* [x] Collect Knowledge Base PDFs into `edge-service/manuals/` (7 PDFs: Arduino Mega 2560 datasheet/pinout/schematic, ATmega2560 complete datasheet, HC-SR04, L298N, etc.).

---

## Milestone 1 — Edge Service Container & Cloud Run Mirror (Tier 2 & Tier 3) ✅
* [x] Scaffold `edge-service/` (`requirements.txt`, `rag_engine.py`, `llm_engine.py`, `app.py`, `Dockerfile`, `.dockerignore`).
* [x] Implement PDF ingestion & FAISS vector index (`PyMuPDF` + `fastembed` ONNX `paraphrase-multilingual-MiniLM-L12-v2`) with page metadata, SHA-256 disk cache (7 PDFs → 1,542 chunks), and unit tests.
* [x] Implement local CPU LLM wrapper (`llama-cpp-python` + `Qwen2.5-1.5B-Instruct Q4_K_M`, `temperature=0.0`, `top_k=5`) and confidence routing logic (`confidence >= tau` → `EDGE_RAG`, else `CLOUD_ESCALATION`).
* [x] Implement FastAPI endpoints (`GET /health`, `POST /api/v1/query`, `POST /api/v1/hardware`) with detailed `timings_ms` and `payload_bytes` instrumentation + 10 passing `pytest` tests.
* [x] Build multi-stage Docker image (pre-baked ONNX, GGUF, FAISS) and run locally on Windows Docker Desktop; verified `/health`, `/docs`, and `/api/v1/query` from both `localhost:8080` and Galaxy S24 over LAN (~2.8–3.1 s warm total).
* [x] Push Docker image to `europe-west1-docker.pkg.dev/benchmate-518623/benchmate-repo/edge-service:v1` and deploy to Google Cloud Run (`europe-west1`, `4 GiB`, `2 vCPU`, `LLM_N_THREADS=2`); verified HTTPS endpoint `https://<YOUR_CLOUD_RUN_URL>.a.run.app` (~98 s cold start, ~9.1 s warm total).
* [x] Tag/commit milestone `edge-cloud-v1`.

---

## Milestone 2 — Android Mobile App (Tier 1, Variant A — v1.0)
* [x] Create Kotlin + Jetpack Compose Android project in `C:\dev\BenchMate\android` (`com.benchmate.app`, `minSdk = 35`, `targetSdk = 37`, `compileSdk = 37`).
* [x] Connect app to Firebase (`benchmate-518623`) via Firebase Assistant: add `google-services.json`, enable Firebase Authentication, Realtime Database, and Firebase AI Logic (*Gemini Developer API*).
* [x] Configure `network_security_config.xml` and permissions (`CAMERA`, `RECORD_AUDIO`, `INTERNET`, local network access for Android 17).
* [x] Implement pure-Kotlin domain models (`BenchQuery`, `BenchResponse`, `ActiveContext`, `RepairLogEntry`, `LightTriggerConfig`) and unit tests (JUnit).
* [ ] Implement `LightTriggerRepository` (`Sensor.TYPE_LIGHT` rolling baseline + relative drop detector + debounce + cooldown) and unit tests for the trigger algorithm.
* [ ] Implement CameraX (`Preview`, `ImageAnalysis`, `ImageCapture`), OpenCV Laplacian variance blur filter, and ML Kit Text Recognition (OCR) pipeline.
* [ ] Implement Voice I/O (`SpeechRecognizer` + `TextToSpeech`) and text fallback input.
* [ ] Implement `BenchRepository` with `EdgeApiDataSource`, `CloudRunDataSource`, `FirebaseAiDataSource` (escalation fallback), and `FirebaseDbDataSource` (Repair Log & Inventory with offline persistence).
* [ ] Build Compose UI screens (MVVM + StateFlow): `BenchScreen` (camera preview, focus indicator, Active Context banner, Scan & Ask button, response card with latency breakdown), `HistoryScreen` (Repair Log & Inventory), and `SettingsScreen` (Edge IP, Cloud URL, `tau`, mode selector).
* [ ] Verify full end-to-end Variant A workflow on physical Galaxy S24 (including offline LAN test with mobile data turned off) and tag release **v1.0**.

---

## Milestone 3 — Variant B: Live Arduino Mega 2560 Serial Bridge (v2.0)
* [ ] Create Git branch `serial-bridge`.
* [ ] Write and flash `arduino-firmware/benchmate_mega.ino` onto Arduino Mega 2560 (`STATUS`, `BLINK <pin>`, `READ A<n>`, `DIGITAL <pin>`, `PWM <pin> <val>`).
* [ ] Implement native Windows bridge `windows-serial-bridge/bridge.py` (FastAPI + `pyserial` on `localhost:8081`) and test locally via PowerShell/Swagger.
* [ ] Connect `edge-service` Docker container to `host.docker.internal:8081` with graceful fallback when unplugged or running on Cloud Run.
* [ ] Add hardware intent routing in `edge-service` and quick-action hardware chips in Android UI.
* [ ] Test full Galaxy S24 → Edge Docker → Windows Bridge → Arduino Mega loop, verify graceful fallback on Cloud Run, merge branch into `main`, and tag release **v2.0**.

---

## Milestone 4 — Benchmark Dataset, Experiments & Presentation
* [ ] Capture 15–20 real photos of Arduino Mega 2560 with Galaxy S24 (10–12 sharp at 480p/1080p/original + 5–6 blurry/dark) into `benchmark/images/`.
* [ ] Author `benchmark/queries.json` with 30–40 labeled test cases (15 In-Domain, 10 Out-of-Domain, 5–10 Hardware commands).
* [ ] Implement automated Benchmark Runner screen in Android app exporting CSV logs (including 1 warm-up request before measured repetitions).
* [ ] Execute Experiment 1 (Edge LAN vs. Cloud Run latency breakdown across resolutions + cold start note), Experiment 2 (bandwidth reduction across 3 configurations), Experiment 3 (`tau` threshold sensitivity + Edge SLM vs. Cloud LLM quality), and Experiment 4 (hardware loop latency + Android Studio Profiler battery/CPU test).
* [ ] Write `benchmark/plot_results.py` (Matplotlib) to generate clean publication-ready charts (including the Galaxy S24 sensor validation chart).
* [ ] Record 2-minute backup demo video and prepare slides + final report for oral defense.
