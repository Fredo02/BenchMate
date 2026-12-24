# BenchMate — Project Instructions for Coding Agents

## 1. Workflow & Discipline (Mandatory)
* **Read `SPEC.md` and `TASKS.md` first** before proposing or writing code.
* **Work incrementally:** implement **one task at a time** from `TASKS.md`.
* **Plan before editing:** propose a short implementation plan and wait for human approval before modifying files.
* **Verify every increment:** build the project, run relevant unit tests (`./gradlew testDebugUnitTest` for Android, `pytest` for Python), and confirm zero compilation errors before marking a task complete.
* **Update `TASKS.md`** after each verified increment and suggest a concise Git commit message.
* **No vibe coding:** explain architectural choices clearly and keep diffs small and reviewable.

---

## 2. Repository Layout (`C:\dev\BenchMate\`)
* `SPEC.md`, `TASKS.md`, `AGENTS.md`, `PROJECT_BLUEPRINT.md` — persistent project documentation.
* `android/` — Tier 1 Android app (Kotlin, Jetpack Compose, Gradle KTS, Android Studio on Windows).
  * `app/src/main/java/com/benchmate/app/model/` — pure Kotlin immutable data classes and enums (NO Android framework imports).
  * `app/src/main/java/com/benchmate/app/domain/` — pure business logic (e.g., `LightTriggerDetector`, routing/benchmark calculations) independently testable with JUnit.
  * `app/src/main/java/com/benchmate/app/data/` — repositories and data sources (`EdgeApiDataSource`, `CloudRunDataSource`, `FirebaseAiDataSource`, `FirebaseDbDataSource`, `SensorRepository`).
  * `app/src/main/java/com/benchmate/app/ui/` — stateless Jetpack Compose screens and ViewModel state holders.
* `edge-service/` — Tier 2 & Tier 3 single Docker container (Python 3.12, FastAPI, PyMuPDF, fastembed, FAISS, llama-cpp-python, `pytest.ini`, `tests/`).
* `windows-serial-bridge/` — Native Windows Python serial bridge (`pyserial` + FastAPI on `localhost:8081`).
* `arduino-firmware/` — Arduino Mega 2560 diagnostic sketch (`benchmate_mega.ino`).
* `benchmark/` — Evaluation dataset (`queries.json`, `images/`), raw CSV results, and Matplotlib plotting scripts.

---

## 3. Android Architectural & Coding Rules
* Follow recommended Android Architecture: **MVVM + Unidirectional Data Flow (UDF)**.
* Expose UI state via immutable data classes wrapped in `StateFlow` (private `MutableStateFlow` inside ViewModel, read-only `StateFlow` exposed to Compose via `collectAsStateWithLifecycle()`).
* Keep `@Composable` functions **stateless** whenever possible (pass state down, pass event lambdas up).
* **Concurrency:** never run network, OpenCV, ML Kit, or I/O work on the Main thread. Use Kotlin Coroutines (`viewModelScope`, `Dispatchers.IO`, `Dispatchers.Default`) and a dedicated `ExecutorService` for CameraX `ImageAnalysis`.
* **Resource & Lifecycle safety:** properly close every CameraX `ImageProxy` in a `finally` block, release OpenCV `Mat` objects explicitly (`mat.release()`), unregister `SensorEventListener` on lifecycle pause/stop, and shut down `TextToSpeech` / `SpeechRecognizer` cleanly.
* **Android 17 (API 37) compliance:** target `minSdk = 35`, `targetSdk = 37`, `compileSdk = 37`. Handle runtime permissions gracefully (`CAMERA`, `RECORD_AUDIO`) and include `network_security_config.xml` for LAN cleartext HTTP to the Edge PC.
* **Multipart API rule:** when calling `POST /api/v1/query` without an image, omit the `image` multipart field entirely (do not send an empty string, which triggers FastAPI `422`).
* **Hardware testing:** never assume an emulator is available; target the physical **Samsung Galaxy S24 (`SM-S921B`)** connected over USB.

---

## 4. Edge / Cloud Python & Docker Rules
* **1:1 Edge–Cloud parity:** `edge-service/Dockerfile` (multi-stage build with `CMAKE_ARGS="-DGGML_NATIVE=OFF"`) must run identically on Windows Docker Desktop (Tier 2) and Google Cloud Run (Tier 3). Bind to `0.0.0.0` and read port from `os.getenv("PORT", "8080")`.
* **CPU & RAM budget (Host: i7-1360P, 16 GB RAM, no dGPU):**
  * Do NOT introduce PyTorch or CUDA dependencies in `edge-service`.
  * Use ONNX-based multilingual embeddings (`fastembed` with `sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2`, cached in `/app/fastembed_cache`) and quantized GGUF models (`Qwen2.5-1.5B-Instruct Q4_K_M`, `temperature=0.0`) via `llama-cpp-python`.
  * Match `LLM_N_THREADS` to available vCPUs (default `4` on Edge PC, `2` on Cloud Run via env var).
* **Graceful hardware fallback:** calls to `ARDUINO_BRIDGE_URL` (`host.docker.internal:8081`) must use short timeouts (`1.5 s`) and never crash the service if unreachable.
* **Instrumentation:** every `/api/v1/query` response must accurately measure and return `timings_ms` (`rag`, `llm`, `serial`, `total`) using `time.perf_counter()` and `payload_bytes` (`request_text`, `image`).
* **Security:** never hardcode API keys, Firebase secrets, or personal credentials in committed files; load via environment variables or local gitignored config files.

---

## 5. Testing Standards
* **Android:** write JUnit unit tests for all `model/` and `domain/` logic (especially `LightTriggerDetector` adaptive threshold, debounce, and cooldown behavior).
* **Python (`edge-service`):** write `pytest` tests (`pytest.ini` sets `pythonpath = .`) for PDF chunking, FAISS retrieval confidence scoring, routing decisions (`confidence >= tau` vs. `< tau`), and FastAPI endpoint response schemas (currently 10 passing tests).
* **Arduino Bridge:** test serial command formatting and timeout/disconnect handling with mocked serial ports before flashing hardware.
