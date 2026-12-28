# BenchMate — System Specification (Type A: 3-Tier Architecture)

## 1. Objective
Build **BenchMate**, a hands-free workbench assistant for electronics and hardware troubleshooting (demonstrated on an **Elegoo / Arduino Mega 2560 R3**) following a **3-Tier Architecture (Mobile ↔ Edge ↔ Cloud)** for the *Mobile, Edge and Cloud Computing* course (Type A project).

The system operates **offline-first** by running on-device quality filtering and OCR on Android, local PDF Retrieval-Augmented Generation (RAG) + compact LLM inference on a Dockerized PC Edge node, and optional live USB serial diagnostics on the Mega 2560. It escalates automatically to the Cloud tier only when local RAG confidence is below a configurable threshold `tau` (or when the Edge node is unreachable in `AUTO_3TIER`), or for cloud-backed Repair Log / Parts Inventory synchronization and Edge-vs-Cloud benchmarking.

---

## 2. Target Environment & Verified Constraints
* **Tier 1 (Mobile):** Samsung Galaxy S24 (`SM-S921B`), Android 17 (API 37).
  * `minSdk = 35`, `targetSdk = 37`, `compileSdk = 37`.
  * **No Android Emulator** (16 GB host RAM limit); always deploy/debug via USB ADB.
  * **Network Security (API 37):** `network_security_config.xml` and `ACCESS_LOCAL_NETWORK` permission allow cleartext HTTP requests to the LAN Edge node while keeping HTTPS for Cloud Run / Firebase.
  * **Verified Android Stack:** Kotlin, Jetpack Compose (Material 3, MVVM + `StateFlow`), CameraX `1.7.0`, OpenCV `4.12.0` (16 KB page-size compatible), ML Kit Text Recognition `16.0.1` (bundled offline), OkHttp `4.12.0`, Firebase BoM (`firebase-auth`, `firebase-database`, `firebase-ai`).
* **Tier 2 (Edge Node):** Windows 11 Pro laptop (Intel Core i7-1360P, 16 GB RAM, Intel Iris Xe integrated GPU, no dedicated GPU) running **Docker Desktop** natively on Windows (no manual WSL2 setup).
  * CPU-only inference: quantized `Qwen2.5-1.5B-Instruct` (`qwen2.5-1.5b-instruct-q4_k_m.gguf`, 1.12 GB, `n_ctx = 2048`, `temperature = 0.0`) via `llama-cpp-python` (compiled with `-DGGML_NATIVE=OFF` for Edge/Cloud CPU portability) and lightweight multilingual ONNX embeddings (`sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2` via `fastembed`), avoiding heavy PyTorch dependencies.
* **Tier 3 (Cloud):** Google Cloud Project `benchmate-518623` (Billing active with $50 credits).
  * Artifact Registry: `europe-west1-docker.pkg.dev/benchmate-518623/benchmate-repo/edge-service:v1`
  * Cloud Run: region `europe-west1` (4 GiB RAM, 2 vCPU, `min-instances=0`, `max-instances=2`, `LLM_N_THREADS=2`), hosting the **identical Docker image** used on Edge for 1:1 benchmarking.
  * Cloud Run HTTPS Endpoint: `https://benchmate-edge-493373757923.europe-west1.run.app`
  * Firebase: linked to `benchmate-518623` (Blaze plan), Realtime Database in `europe-west1` (`https://benchmate-518623-default-rtdb.europe-west1.firebasedatabase.app`), Firebase Anonymous Auth, Firebase AI Logic (*Gemini Developer API* using **`gemini-3.5-flash-lite`**; App Check currently in Monitor/Unenforced mode — auto-enforces **Jan 21, 2027**).
* **MCU (Variant B):** Elegoo Mega 2560 R3 (100% Arduino Mega 2560 compatible) connected via USB to Windows host.

---

## 3. Functional Requirements

### 3.1 Tier 1 — Mobile App (`android/`, Kotlin + Jetpack Compose + MVVM) — ✅ Implemented (v1.0)
1. **Live Camera & Blur Feedback:**
   * **CameraX `1.7.0`** (`Preview` in `ImplementationMode.COMPATIBLE` + `.clip()`, `ImageAnalysis` at 640×480 throttled to 200 ms, `ImageCapture`).
   * Real-time sharpness via **OpenCV `4.12.0`** Laplacian variance on Y-plane (`DEFAULT_BLUR_THRESHOLD = 80.0`) with live green (`SHARP`) / red (`BLURRY`) badge.
2. **Dual Capture Trigger (Hands-Free + Manual):**
   * **Ambient Light Sensor Trigger (`Sensor.TYPE_LIGHT`, `STK33F11`):** Sampled at `SENSOR_DELAY_NORMAL` (native 5 Hz / 200 ms) through a **3-sample median filter** to eliminate under-display AMOLED 0 lx glitches. Rolling 2-second `baselineLux`; triggers when `baselineLux >= 5 lx` and `lux < 30%` of baseline (or `<= 2 lx`) for `>= 400 ms`, with haptic feedback, 300 ms hand-retraction delay, 3000 ms cooldown, and **automatic baseline recalibration at cooldown end** (plus intermediate shadow freeze/2s drift adaptation). Toggleable via UI switch. *(Note: Proximity sensor Palm Proximity v2 was empirically tested via Phyphox and excluded because it does not emit hand-wave transitions to third-party apps on Galaxy S24.)*
   * **Manual Fallback:** **"Scansiona e Chiedi"** (capture → OCR → auto-open mic showing `🎤 Parla ora...` → auto-submit) and **"Solo OCR"** buttons.
3. **On-Device Filtering & OCR:**
   * Reject blurry captures locally via OpenCV Laplacian variance before any network call.
   * Run bundled **ML Kit Text Recognition (`16.0.1`)** on-device; `OcrContextExtractor` recognizes **Elegoo/Arduino Mega 2560** (including front silkscreen without `MEGA 2560`: `COMMUNICATION`, `TX1-3/RX1-3`, `SDA 20`, `SCL 21`, `A8–A15`, `ELEGOO`), `HC-SR04`, `L298N`, `DHT11/22`, `MPU-6050`, `RC522`.
   * Store detected device as **Active Context** in the UI header with a `✕` clear button. When `deviceLabel` is known, send only the clean label as `active_context` (omitting noisy raw OCR tokens) to keep FAISS retrieval clean.
4. **Voice & Text Interaction:**
   * Android `SpeechRecognizer` (`it-IT`, partial results) + `VoiceTextNormalizer` (fixes Italian STT errors on electronics acronyms: `I2C`, `PWM`, `SPI`, `UART`, `GND`, `SDA`, `SCL`, `A0`) + editable text fallback (`adjustResize` + `.imePadding()`).
   * Read responses aloud via Android `TextToSpeech` (`it-IT`, markdown sanitized) and display answer text, source PDF/page citation, route badge, confidence score, and full latency breakdown (`RTT`, `RAG`, `LLM`, `Server`).
5. **Backend Mode Switcher & Offline-First Sync:**
   * `SettingsScreen` persists Edge LAN URL, Cloud Run HTTPS URL, `tau` (slider + presets `0.50`, `0.65`, `0.80`), and execution mode (`AUTO_3TIER`, `FORCE_EDGE`, `FORCE_CLOUD_RUN`) in `SharedPreferences`, with `/health` Ping cards.
   * `HistoryScreen` syncs **Repair Log** (`/repair_logs/<uid>/`) and **Parts Inventory** (`/inventory/<uid>/`) to **Firebase Realtime Database** (`setPersistenceEnabled(true)`, `keepSynced(true)`) protected by **Firebase Anonymous Auth**.
6. **Benchmark Runner Screen (Milestone 4):**
   * Built-in test runner that loads `queries.json` and test images, executes automated batches against Edge LAN and Cloud Run (with 1 warm-up request before steady-state measurements), and exports per-request timing/bandwidth metrics to CSV.

### 3.2 Tier 2 — Edge Service (`edge-service/`, Python + FastAPI + Docker) — ✅ Implemented (`edge-cloud-v1`)
1. **Single Container Architecture (Offline-Ready):**
   * Multi-stage `python:3.12-slim` container listening on `$PORT` (default `8080`). Identical container deployed locally on Windows Docker Desktop and remotely on Google Cloud Run.
   * Pre-bakes ONNX embedding cache (`/app/fastembed_cache`), pre-built FAISS index (`/app/faiss_index`), Knowledge Base PDFs (`/app/manuals`), and quantized GGUF model (`/app/models`) for 100% offline Edge execution.
2. **Local PDF RAG Engine:**
   * Ingest PDFs from `manuals/` using `PyMuPDF`, chunk text (`chunk_size=800`, `overlap=150`) with page metadata, compute multilingual ONNX embeddings via `fastembed` (`paraphrase-multilingual-MiniLM-L12-v2`), and index in **FAISS** (`IndexFlatIP` on L2-normalized vectors) with SHA-256 disk caching.
   * Current verified Knowledge Base: **7 PDFs → 1,542 indexed chunks**, `top_k = 5`.
3. **Local LLM Inference & Confidence Routing:**
   * Retrieve top-k chunks and compute `max_similarity` (`confidence`).
   * If query matches a hardware diagnostic intent and `ARDUINO_BRIDGE_URL` (`host.docker.internal:8081`) is reachable, route to `EDGE_SERIAL`.
   * Else if `confidence >= tau`, generate a concise response locally via `llama-cpp-python` (`temperature = 0.0`, `route_taken = EDGE_RAG`).
   * Else (`confidence < tau`), return `route_taken = CLOUD_ESCALATION` so Tier 3 answers the out-of-domain query.
4. **Telemetry Instrumentation:**
   * Every response returns `timings_ms` (`rag`, `llm`, `serial`, `total`) measured via `time.perf_counter()` and `payload_bytes` (`request_text`, `image`).

### 3.3 Tier 3 — Cloud Services (Cloud Run + Firebase) — ✅ Verified
1. **Cloud Run Benchmark Mirror:** Hosts the exact same `edge-service` Docker container in `europe-west1` (`https://benchmate-edge-493373757923.europe-west1.run.app`) for controlled Edge vs. Cloud latency and throughput comparison.
2. **Cloud AI Escalation:** **Firebase AI Logic (`gemini-3.5-flash-lite`)** invoked by `BenchRepository` when Edge RAG returns `CLOUD_ESCALATION` or when Edge LAN is unreachable in `AUTO_3TIER`.
3. **Persistent Storage & Auth:** **Firebase Realtime Database** (`europe-west1`) storing Repair Logs and Parts Inventory with offline persistence, secured via **Firebase Authentication**.

### 3.4 Variant B — Live Arduino Mega 2560 Serial Bridge (`windows-serial-bridge/` + `arduino-firmware/`) — 🔜 Milestone 3
1. **Arduino Sketch (`benchmate_mega.ino`):** Listens on Serial (`115200` baud) for simple commands (`STATUS`, `BLINK <pin>`, `READ A<n>`, `DIGITAL <pin>`, `PWM <pin> <val>`) and replies with compact JSON.
2. **Windows Serial Bridge (`bridge.py`):** Native Windows FastAPI + `pyserial` microservice on `localhost:8081` bridging `COM` port ↔ HTTP so the Docker container can access USB serial via `host.docker.internal:8081`.
3. **Graceful Fallback:** If the bridge is unreachable (e.g., Arduino unplugged or running on Cloud Run), `edge-service` uses a 1.5 s timeout, reports `arduino_connected: false`, and operates normally in Variant A mode.

---

## 4. REST API Contract (`edge-service`, Port 8080)
* `GET /health` → `{ "status": "ok", "mode": "EDGE|CLOUD", "arduino_connected": bool, "indexed_pdfs": int, "indexed_chunks": int, "llm_loaded": bool }`
* `POST /api/v1/query`
  * Input (`multipart/form-data`): `question` (string), `ocr_text` (optional string), `active_context` (optional string), `tau` (float, default `0.65`), `image` (optional multipart file — omit when unused; do not send empty string).
  * Output: `{ "answer": string, "route_taken": "EDGE_RAG|EDGE_SERIAL|CLOUD_ESCALATION", "confidence": float, "sources": [{"pdf": string, "page": int, "score": float}], "timings_ms": {"rag": float, "llm": float, "serial": float, "total": float}, "payload_bytes": {"request_text": int, "image": int} }`
* `POST /api/v1/hardware`
  * Input: `{ "command": "BLINK 13" | "READ A0" | "STATUS" }`
  * Output: `{ "ok": bool, "raw_response": object, "latency_ms": float }`

---

## 5. Experimental Evaluation & Acceptance Criteria (Milestone 4)
1. **Latency Breakdown (Edge LAN vs. Cloud Run):** Measure `T_mobile_pre`, `T_upload`, `T_compute`, `T_download`, `T_total` across 30 queries and 3 image resolutions (480p, 1080p, original), repeated 3–5 times (mean & std dev) after 1 warm-up call; document Cloud Run cold-start penalty separately.
2. **Bandwidth Reduction:** Compare *Naive Cloud* (raw HD images) vs. *Mobile Filter* (OpenCV blur rejection + ML Kit OCR) vs. *Full 3-Tier* (Edge RAG + JSON sync to Firebase).
3. **Routing Threshold Sensitivity:** Evaluate `tau` in `{0.50, 0.65, 0.80}` on labeled In-Domain vs. Out-of-Domain queries (% offline resolution, routing accuracy, answer quality — including Edge 1.5B SLM vs. Cloud `gemini-3.5-flash-lite` comparison).
4. **Hardware Loop & Mobile Energy:** Measure `Mobile → Edge → Arduino` round-trip latency (ms) and compare Android CPU/battery usage (continuous 30 FPS `ImageAnalysis` vs. event-driven light sensor trigger).
