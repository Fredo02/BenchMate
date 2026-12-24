## 1\. Objective

Build **BenchMate**, a hands-free workbench assistant for electronics and hardware troubleshooting (demonstrated on an **Arduino Mega 2560**) following a **3-Tier Architecture (Mobile ↔ Edge ↔ Cloud)** for the *Mobile, Edge and Cloud Computing* course (Type A project).

The system operates **offline-first** by running on-device quality filtering and OCR on Android, local PDF Retrieval-Augmented Generation (RAG) + compact LLM inference on a Dockerized PC Edge node, and optional live USB serial diagnostics on the Arduino Mega 2560\. It escalates automatically to the Cloud tier only when local RAG confidence is below a configurable threshold `tau`, or for cloud-backed Repair Log / Parts Inventory synchronization and Edge-vs-Cloud benchmarking.

\-------------------------------------------------------------------------------- 

## 2\. Target Environment &amp; Verified Constraints

* **Tier 1 (Mobile):** Samsung Galaxy S24 (`SM-S921B`), Android 17 (API 37).
  * `minSdk = 35`, `targetSdk = 37`, `compileSdk = 37`.
  * **No Android Emulator** (16 GB host RAM limit); always deploy/debug via USB ADB.
  * **Network Security (API 37):** Configure `network_security_config.xml` and local network permissions to allow cleartext HTTP requests to the LAN Edge node while keeping HTTPS for Cloud Run / Firebase.
* **Tier 2 (Edge Node):** Windows 11 Pro laptop (Intel Core i7-1360P, 16 GB RAM, Intel Iris Xe integrated GPU, no dedicated GPU) running **Docker Desktop** natively on Windows (no manual WSL2 setup).
  * CPU-only inference: use quantized 1B–1.5B GGUF models (`Qwen2.5-1.5B-Instruct` or `Gemma-3-1B-it` `Q4_K_M`) and lightweight ONNX embeddings (`fastembed`), avoiding heavy PyTorch dependencies.
* **Tier 3 (Cloud):** Google Cloud Project `benchmate-518623` (Billing active with $50 credits).
  * Artifact Registry: `europe-west1-docker.pkg.dev/benchmate-518623/benchmate-repo`
  * Cloud Run: region `europe-west1` (hosts the **identical Docker image** used on Edge for 1:1 benchmarking).
  * Firebase: linked to `benchmate-518623` (Blaze plan), Realtime Database in `europe-west1`, Firebase Auth, Firebase AI Logic (*Gemini Developer API*).
* **MCU (Variant B):** Arduino Mega 2560 connected via USB to Windows host.

\-------------------------------------------------------------------------------- 

## 3\. Functional Requirements

### 3.1 Tier 1 — Mobile App (`android/`, Kotlin + Jetpack Compose + MVVM)

1. **Live Camera &amp; Blur Feedback:**
  * Use **CameraX** (`Preview`, `ImageAnalysis`, `ImageCapture`) with rear camera.
  * Compute frame sharpness in real time using **OpenCV** (Laplacian variance) and display a live focus indicator (green = sharp, red = blurry).
2. **Dual Capture Trigger (Hands-Free + Manual):**
  * **Ambient Light Sensor Trigger (** **Sensor.TYPE\_LIGHT** **,** **STK33F11** **):** Maintain a rolling 2-second `baselineLux`. Trigger capture when `baselineLux &gt;= 5 lx` and current illuminance drops below `30%` of baseline (or `&lt;= 2 lx`) for at least `400 ms`. Provide haptic feedback, wait `300 ms` (hand retraction / anti-shake), capture frame, and enforce a `3000 ms` cooldown. *(Note: Proximity sensor* *Palm Proximity v2* *was empirically tested and excluded because it does not emit hand-wave transitions to third-party apps on Galaxy S24.)*
  * **Manual Fallback:** Always provide an on-screen **"Scansiona e Chiedi"** button (and optional Volume key shortcut) that executes the same capture + voice/text flow.
3. **On-Device Filtering &amp; OCR:**
  * Reject blurry captures locally via OpenCV Laplacian variance before any network call.
  * Run **ML Kit Text Recognition (OCR)** on-device to extract silkscreen labels/codes (e.g., `MEGA 2560`, `ATMEGA2560`, pin labels).
  * Store the detected board/component as **Active Context** in the UI header so follow-up questions can be asked without holding up the phone or re-scanning.
4. **Voice &amp; Text Interaction:**
  * Capture user questions via Android `SpeechRecognizer` (with text input fallback for noisy environments).
  * Read responses aloud via Android `TextToSpeech` (TTS) and display answer text, source PDF/page citation, route taken (`EDGE_RAG`, `EDGE_SERIAL`, `CLOUD_ESCALATION`), confidence score, and latency breakdown.
5. **Backend Mode Switcher &amp; Offline-First Sync:**
  * Settings screen to configure Edge LAN IP (`