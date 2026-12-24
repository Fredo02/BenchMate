# BenchMate — System Specification (Type A: 3-Tier Architecture)

## 1. Objective
Build **BenchMate**, a hands-free workbench assistant for electronics and hardware troubleshooting (demonstrated on an **Arduino Mega 2560**) following a **3-Tier Architecture (Mobile ↔ Edge ↔ Cloud)** for the *Mobile, Edge and Cloud Computing* course (Type A project).

The system operates **offline-first** by running on-device quality filtering and OCR on Android, local PDF Retrieval-Augmented Generation (RAG) + compact LLM inference on a Dockerized PC Edge node, and optional live USB serial diagnostics on the Arduino Mega 2560. It escalates automatically to the Cloud tier only when local RAG confidence is below a configurable threshold `tau`, or for cloud-backed Repair Log / Parts Inventory synchronization and Edge-vs-Cloud benchmarking.

---

## 2. Target Environment & Verified Constraints
* **Tier 1 (Mobile):** Samsung Galaxy S24 (`SM-S921B`), Android 17 (API 37).
  * `minSdk = 35`, `targetSdk = 37`, `compileSdk = 37`.
  * **No Android Emulator** (16 GB host RAM limit); always deploy/debug via USB ADB.
  * **Network Security (API 37):** Configure `network_security_config.xml` and local network permissions to allow cleartext HTTP requests to the LAN Edge node while keeping HTTPS for Cloud Run / Firebase.
* **Tier 2 (Edge Node):** Windows 11 Pro laptop (Intel Core i7-1360P, 16 GB RAM, Intel Iris Xe integrated GPU, no dedicated GPU) running **Docker Desktop** natively on Windows (no manual WSL2 setup).
  * CPU-only inference: quantized `Qwen2.5-1.5B-Instruct` (`qwen2.5-1.5b-instruct-q4_k_m.gguf`, 1.12 GB, `n_ctx = 2048`, `temperature = 0.0`) via `llama-cpp-python` (compiled with `-DGGML_NATIVE=OFF` for Edge/Cloud CPU portability) and lightweight multilingual ONNX embeddings (`sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2` via `fastembed`), avoiding heavy PyTorch dependencies.
* **Tier 3 (Cloud):** Google Cloud Project `benchmate-518623` (Billing active with $50 credits).
  * Artifact Registry: `europe-west1-docker.pkg.dev/benchmate-518623/benchmate-repo/edge-service:v1`
  * Cloud Run: region `europe-west1` (`4 GiB RAM`, `2 vCPU`, `min-instances=0`, `max-instances=2`, `LLM_N_THREADS=2`), hosting the **identical Docker image** used on Edge for 1:1 benchmarking.
  * Cloud Run HTTPS Endpoint: `https://<YOUR_CLOUD_RUN_URL>.a.run.app/`
  * Firebase: linked to `benchmate-518623` (Blaze plan), Realtime Database in `europe-west1`, Firebase Auth, Firebase AI Logic (*Gemini Developer API*).
* **MCU (Variant B):** Arduino Mega 2560 connected via USB to Windows host.

---

## 3. Functional Requirements

### 3.1 Tier 1 — Mobile App (`android/`, Kotlin + Jetpack Compose + MVVM)
1. **Live Camera & Blur Feedback:**
   * Use **CameraX** (`Preview`, `ImageAnalysis`, `ImageCapture`) with rear camera.
   * Compute frame sharpness in real time using **OpenCV** (Laplacian variance) and display a live focus indicator (green = sharp, red = blurry).
2. **Dual Capture Trigger (Hands-Free + Manual):**
   * **Ambient Light Sensor Trigger (`Sensor.TYPE_LIGHT`, `STK33F11`):** Maintain a rolling 2-second `baselineLux`. Trigger capture when `baselineLux >= 5 lx` and current illuminance drops below 30% of baseline (or `<= 2 lx`) for at least `400 ms`. Provide haptic feedback, wait `300 ms` (hand retraction / anti-shake), capture frame, and enforce a `3000 ms` cooldown. *(Note: Proximity sensor `Palm Proximity v2` was empirically tested and excluded because it does not emit hand-wave transitions to third-party apps on Galaxy S24.)*
   * **Manual Fallback:** Always provide an on-screen **"Scansiona e Chiedi"** button (and optional Volume key shortcut) that executes the same capture + voice/text flow.
3. **On-Device Filtering & OCR:**
   * Reject blurry captures locally via OpenCV Laplacian variance before any network call.
   * Run **ML Kit Text Recognition (OCR)** on-device to extract silkscreen labels/codes (e.g., `MEGA 2560`, `ATMEGA2560`, pin labels).
   * Store the detected board/component as **Active Context** in the UI header so follow-up questions can be asked without holding up the phone or re-scanning.
4. **Voice & Text Interaction:**
   * Capture user questions via Android `SpeechRecognizer` (with text input fallback for noisy environments).
   * Read responses aloud via Android `TextToSpeech` (TTS) and display answer text, source PDF/page citation, route taken (`EDGE_RAG`, `EDGE_SERIAL`, `CLOUD_ESCALATION`), confidence score, and latency breakdown.
5. **Backend Mode Switcher & Offline-First Sync:**
   * Settings screen to configure Edge LAN IP (`<PC_IP>:8080`), Cloud Run HTTPS URL (`https://<YOUR_CLOUD_RUN_URL>.a.run.app/`), routing threshold `tau` (default `0.65`), and execution mode (`AUTO_3TIER`, `FORCE_EDGE`, `FORCE_CLOUD_RUN`).
   * Save Repair Log entries and Parts Inventory updates to **Firebase Realtime Database** (with offline persistence enabled) protected by **Firebase Authentication**.
6. **Benchmark Runner Screen:**
   * Built-in test runner that loads `queries.json` and test images, executes automated batches against Edge LAN and Cloud Run (with 1 warm-up request before steady-state measurements), and exports per-request timing/bandwidth metrics to CSV.

### 3.2 Tier 2 — Edge Service (`edge-service/`, Python + FastAPI + Docker)
1. **Single Container Architecture (Offline-Ready):**
   * Multi-stage `python:3.12-slim` container listening on `$PORT` (default `8080`). Identical container deployed locally on Windows Docker Desktop and remotely on Google Cloud Run.
   * Pre-bakes the ONNX embedding cache (`/app/fastembed_cache`), pre-built FAISS index (`/app/faiss_index`), Knowledge Base PDFs (`/app/manuals`), and quantized GGUF model (`/app/models`) for 100% offline Edge execution.
2. **Local PDF RAG Engine:**
   * Ingest PDFs from `manuals/` using `PyMuPDF` (`pymupdf`), chunk text (`chunk_size=800`, `overlap=150`) with page metadata, compute multilingual ONNX embeddings via `fastembed` (`paraphrase-multilingual-MiniLM-L12-v2`), and index in **FAISS** (`IndexFlatIP` on L2-normalized vectors) with SHA-256 disk caching.
   * Current verified Knowledge Base: **7 PDFs → 1,542 indexed chunks**, `top_k = 5`.
3. **Local LLM Inference & Confidence Routing:**
   * Retrieve top-k chunks and compute `max_similarity` (`confidence`).
   * If the query matches a hardware diagnostic intent and `ARDUINO_BRIDGE_URL` is reachable (`host.docker.internal:8081`), route to `EDGE_SERIAL`.
   * Else if `confidence >= tau`, generate a concise response locally via `llama-cpp-python` (`temperature = 0.0`, `route_taken = EDGE_RAG`).
   * Else (`confidence < tau`), return `route_taken = CLOUD_ESCALATION` so Tier 3 answers the out-of-domain query.
4. **Telemetry Instrumentation:**
   * Every response returns `timings_ms` (`rag`, `llm`, `serial`, `total`) measured via `time.perf_counter()` and `payload_bytes` (`request_text`, `image`) for experimental evaluation.

### 3.3 Tier 3 — Cloud Services (Cloud Run + Firebase)
1. **Cloud Run Benchmark Mirror:** Hosts the exact same `edge-service` Docker container in `europe-west1` (`https://<YOUR_CLOUD_RUN_URL>.a.run.app/`) for controlled Edge vs. Cloud latency and throughput comparison.
2. **Cloud AI Escalation:** **Firebase AI Logic (Gemini Developer API)** invoked when local Edge RAG confidence is `< tau`.
3. **Persistent Storage & Auth:** **Firebase Realtime Database** (`europe-west1`) storing Repair Logs and Parts Inventory, secured via **Firebase Authentication**.

### 3.4 Variant B — Live Arduino Mega 2560 Serial Bridge (`windows-serial-bridge/` + `arduino-firmware/`)
1. **Arduino Sketch (`benchmate_mega.ino`):** Listens on Serial (`115200` baud) for simple commands (`STATUS`, `BLINK <pin>`, `READ A<n>`, `DIGITAL <pin>`, `PWM <pin> <val>`) and replies with compact JSON.
2. **Windows Serial Bridge (`bridge.py`):** Native Windows FastAPI + `pyserial` microservice on `localhost:8081` bridging COM port ↔ HTTP so the Docker container can access USB serial via `host.docker.internal:8081`.
3. **Graceful Fallback:** If the bridge is unreachable (e.g., Arduino unplugged or running on Cloud Run), `edge-service` uses a `1.5 s` timeout, reports `arduino_connected: false`, and operates normally in Variant A mode.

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

## 5. Experimental Evaluation & Acceptance Criteria
1. **Latency Breakdown (Edge LAN vs. Cloud Run):** Measure `T_mobile_pre`, `T_upload`, `T_compute`, `T_download`, `T_total` across 30 queries and 3 image resolutions (480p, 1080p, original), repeated 3–5 times (mean & std dev) after 1 warm-up call; document Cloud Run cold-start penalty separately.
2. **Bandwidth Reduction:** Compare *Naive Cloud* (raw HD images) vs. *Mobile Filter* (OpenCV blur rejection + ML Kit OCR) vs. *Full 3-Tier* (Edge RAG + JSON sync to Firebase).
3. **Routing Threshold Sensitivity:** Evaluate `tau` in `{0.50, 0.65, 0.80}` on labeled In-Domain vs. Out-of-Domain queries (% offline resolution, routing accuracy, answer quality — including Edge 1.5B SLM vs. Cloud LLM comparison).
4. **Hardware Loop & Mobile Energy:** Measure Mobile → Edge → Arduino round-trip latency (ms) and compare Android CPU/battery usage (continuous 30 FPS `ImageAnalysis` vs. event-driven light sensor trigger).
