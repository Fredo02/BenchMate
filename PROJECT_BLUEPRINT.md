# BenchMate — Blueprint Completo & Memoria di Progetto

Questo documento racchiude tutte le decisioni progettuali, le verifiche hardware/cloud, i risultati sperimentali raccolti e l'organizzazione del lavoro fino al completamento della **Milestone 2 (`v1.0` — Variante A completa)**, per permettere di riprendere lo sviluppo in una nuova chat (Milestone 3 e Milestone 4) senza perdere alcun contesto.

---

## 1. Inquadramento Corso & Obiettivo Voto
* **Corso:** Mobile, Edge and Cloud Computing.
* **Tipologia scelta:** **Type A (3-Tier Architecture)** — punteggio progetto fino a **31 punti** (con soglia `>= 31` = **30L** sommando Progetto, Orale e GCP Skill Badge).
* **I 5 pilastri obbligatori coperti da BenchMate:**
  1. **Mobile sensing:** CameraX (posteriore), Microfono (`SpeechRecognizer` + `TextToSpeech`) e Sensore di Luce Ambientale (`STK33F11` per trigger hands-free).
  2. **Edge computing:** PC Windows con Docker Desktop che esegue RAG locale sui PDF + inferenza LLM su CPU + (in Variante B) controllo seriale dell'Elegoo/Arduino Mega 2560, confrontato direttamente con Cloud Run.
  3. **Cloud service:** Google Cloud Run (mirror 1:1 del container Edge), Firebase Realtime Database (Repair Log & Inventario offline-first), Firebase Authentication e Firebase AI Logic (*Gemini Developer API* con `gemini-3.5-flash-lite` per escalation fuori dominio).
  4. **Communication:** Mobile ↔ Edge (HTTP/REST su LAN/hotspot) ed Edge ↔ Cloud / Mobile ↔ Cloud (HTTPS verso Cloud Run e Firebase).
  5. **Evaluation:** Campagna sperimentale riproducibile su latenza scomposta, riduzione banda, sensibilità della soglia `tau`, latenza del loop hardware e consumo energetico mobile.

---

## 2. Come Funziona BenchMate (Flusso Utente & Demo d'Esame)
BenchMate è un assistente vocale e visivo da banco per elettronica e riparazioni, pensato per chi lavora con le mani occupate e manuali PDF tecnici lunghi (es. datasheet ATmega2560 > 400 pagine).

### Flusso passo-passo nell'app (`v1.0`)
1. **Inquadratura (`CameraPreviewPanel`):** l'utente punta la fotocamera posteriore dell'S24 verso l'**Elegoo Mega 2560 R3** (o altro componente) sul tavolo. Un badge live calcolato con **OpenCV `4.12.0`** (varianza del Laplaciano, soglia `80.0`) segnala se il frame è a fuoco (`SHARP`, verde) o mosso (`BLURRY`, rosso).
2. **Trigger dello scatto (due modalità sempre attive):**
   * *Hands-free (sensore di luce frontale `STK33F11`, disattivabile via switch):* passando la mano a 2–5 cm davanti alla parte superiore dello schermo, il calo di lux innesca una vibrazione di conferma, una pausa anti-micromosso di 300 ms e lo scatto `ImageCapture`.
   * *Manuale:* pulsante **"Scansiona e Chiedi"** (scatto → OCR → apertura automatica microfono con etichetta `🎤 Parla ora...` → invio automatico) e **"Solo OCR"** (per fare domande testuali o vocali con calma).
3. **Pre-processing On-Device (Tier 1):** OpenCV scarta foto sfocate (`var < 80.0`); **ML Kit OCR `16.0.1`** (bundled offline) estrae le sigle serigrafate e `OcrContextExtractor` riconosce la scheda (anche dal solo lato frontale dell'Elegoo senza scritta `MEGA 2560`) impostando **Active Context** in alto con tasto `✕` per azzerarlo.
4. **Domanda & Contesto Attivo:** `SpeechRecognizer` (`it-IT`) + `VoiceTextNormalizer` (corregge acronimi elettronici come `"i due c"` → `I2C`, `PWM`, `SPI`, `UART`, `GND`, `SDA`, `SCL`, `A0`) + fallback testuale sempre editabile.
5. **Risposta, Escalation & Persistenza:** `BenchRepository` instrada la query in base alla modalità (`AUTO_3TIER`, `FORCE_EDGE`, `FORCE_CLOUD_RUN`), fa escalation automatica su **Firebase AI (`gemini-3.5-flash-lite`)** se `confidence < tau` o se Edge LAN è irraggiungibile, salva in modalità **offline-first** su Firebase Realtime Database (`repair_logs` e `inventory`), legge la risposta via **Text-to-Speech (`it-IT`)** e mostra fonte PDF, rotta usata e breakdown delle latenze (`RTT`, `RAG`, `LLM`, `Server`).

### Demo live all'esame (2 minuti)
* **Rete:** usare l'**hotspot dello smartphone** collegato al portatile (evitare Eduroam/Wi-Fi universitario per evitare *client isolation*). Spegnere i dati mobili sull'S24 dimostra dal vivo il funzionamento 100% offline Mobile ↔ Edge + cache offline di Firebase RTDB.
* **Warm-up pre-demo:** inviare 1 query di warm-up verso Edge e Cloud Run ~1 minuto prima della demo per evitare il cold start di Cloud Run (~55–98 s) durante la presentazione.
* **Sequenza sul tavolo:**
  1. Inquadrare l'Elegoo Mega 2560, passare la mano davanti allo schermo (o premere *Scansiona e Chiedi*) e chiedere a voce i pin I2C → risposta locale da Edge anche offline (~2,6–3,1 s).
  2. *(Variante B — Milestone 3)* Chiedere *"Fai lampeggiare il LED sul pin 13"* o *"Leggi la tensione su A0"* → il PC Edge comanda fisicamente l'Elegoo Mega via USB.
  3. Azzerare il contesto (`✕`) e fare una domanda assente dai PDF (es. *"Come funziona il ponte di Wheatstone?"*) → escalation automatica al Cloud (**Firebase AI `gemini-3.5-flash-lite`**, ~3,3 s) + salvataggio su **Firebase Realtime Database** visibile in `HistoryScreen`.
  4. Switch in `SettingsScreen` tra modalità *Solo Edge* e *Solo Cloud* per mostrare dal vivo il confronto di latenza.
* **Paracadute:** tenere il terminale Docker visibile sul portatile durante la demo e registrare un video di backup da 2 minuti.

---

## 3. Divisione dei Tier e dei Compiti
| Livello | Hardware | Responsabilità principali | Stack Tecnologico Verificato |
| :--- | :--- | :--- | :--- |
| **Tier 1 — Mobile (`v1.0` ✅)** | Samsung Galaxy S24 (`SM-S921B`, Android 17 / API 37) | Acquisizione (CameraX, Mic, Sensore Luce `STK33F11`), blur filter on-device (OpenCV), OCR on-device (ML Kit), Contesto Attivo, TTS, routing 3-Tier, UI MVVM (3 schermate), persistenza offline RTDB, Benchmark Runner (M4) | Kotlin, Jetpack Compose, MVVM, StateFlow, Coroutines, CameraX 1.7.0, OpenCV 4.12.0, ML Kit OCR 16.0.1, OkHttp 4.12.0, SpeechRecognizer/TTS, Firebase SDK (Auth, RTDB, AI Logic `gemini-3.5-flash-lite`) |
| **Tier 2 — Edge (`edge-cloud-v1` ✅)** | Portatile Windows 11 Pro (i7-1360P, 16 GB RAM, Iris Xe, no dGPU) | Server API Dockerizzato su LAN (100% offline-ready), RAG locale su PDF, inferenza LLM compatta su CPU, decisione routing tramite soglia `tau`, telemetria tempi/payload, inoltro comandi Arduino (M3) | Docker Desktop su Windows, Python 3.12, FastAPI, PyMuPDF, `fastembed` (ONNX `paraphrase-multilingual-MiniLM-L12-v2`), FAISS, `llama-cpp-python` (`-DGGML_NATIVE=OFF`) + `Qwen2.5-1.5B-Instruct Q4_K_M` |
| **Bridge Hardware (M3 🔜)** | Host Windows 11 + **Elegoo Mega 2560 R3** (USB) | Micro-servizio nativo Windows per esporre la porta seriale `COMx` via HTTP al container Docker (`host.docker.internal:8081`); sketch diagnostico su MCU | Python nativo Windows (`pyserial` + FastAPI su `localhost:8081`), Arduino C++ (`benchmate_mega.ino`) |
| **Tier 3 — Cloud (✅)** | Google Cloud Platform (`benchmate-518623`, `europe-west1`) | Mirror 1:1 del container Docker su Cloud Run per benchmark Edge vs. Cloud; fallback AI per query fuori dominio; auth e storage persistente sincronizzato | Google Cloud Run (`https://benchmate-edge-493373757923.europe-west1.run.app`), Artifact Registry (`benchmate-repo`), Firebase RTDB (`europe-west1`), Firebase Auth, Firebase AI Logic (`gemini-3.5-flash-lite`) |

---

## 4. Setup Tecnico, Verifiche & Scoperte Empiriche Completate

### 4.1 Ambiente di Sviluppo (100% Windows, zero WSL manuale)
* **Tooling su Windows nativo:** Docker Desktop, VS Code, Google Cloud CLI (`gcloud`), Android Studio (Rabbit 3 / 2026.2.3 Patch 1).
* **Cartella unica:** `C:\dev\BenchMate\`.
* **Budget RAM (16 GB):** NON usare l'emulatore Android; debuggare sempre sull'S24 fisico via USB ADB; limite RAM Docker Desktop 4–5 GB.
* **Firewall Windows:** regola inbound `BenchMate Edge 8080` attiva e verificata dal Galaxy S24 (IP tipico Wi-Fi casa: `http://192.168.1.237:8080`).

### 4.2 Account Google Cloud, Cloud Run & Firebase (Verificati & Operativi)
* **GCP Project ID:** `benchmate-518623` (crediti didattici $50 attivi).
* **Artifact Registry:** `europe-west1-docker.pkg.dev/benchmate-518623/benchmate-repo/edge-service:v1`.
* **Google Cloud Run (`benchmate-edge`, `europe-west1`):**
  * **URL HTTPS:** `https://benchmate-edge-493373757923.europe-west1.run.app`
  * **Configurazione:** 4 GiB RAM, 2 vCPU, `timeout=120s`, `min-instances=0`, `max-instances=2`, `LLM_N_THREADS=2`, `--allow-unauthenticated`.
* **Firebase (`benchmate-518623`, piano Blaze):**
  * **Realtime Database:** `https://benchmate-518623-default-rtdb.europe-west1.firebasedatabase.app` (nodi `/repair_logs/<uid>/` e `/inventory/<uid>/`, persistenza offline attiva).
  * **Authentication:** Anonymous Auth attiva.
  * **Firebase AI Logic:** modello **`gemini-3.5-flash-lite`** verificato (nota: `gemini-2.5-flash` dismesso per nuovi utenti).
  * **⚠️ ATTENZIONE APP CHECK:** App Check per AI Logic è attualmente impostato su **Non applicata (solo monitoraggio)**, ma Firebase ha avvisato che **verrà riapplicato automaticamente il 21 gennaio 2027**. Se l'esame/demo è dopo il 21/01/2027, integrare `firebase-appcheck-debug` (o Play Integrity) prima della consegna!

### 4.3 Validazione Empirica Sensori Galaxy S24 (Phyphox & Test Live)
* **Prossimità (`Palm Proximity Sensor version 2`, Samsung):** **SCARTATO** (nessun evento di transizione al passaggio della mano da app terze).
* **Luce Ambientale (`STK33F11 Light`, Sitronix, under-display AMOLED, 5 Hz):** **PROMOSSO**.
* **Fix empirici scoperti in Milestone 2:**
  * Con `SENSOR_DELAY_GAME` lo `STK33F11` under-display emetteva glitch spuri a `0 lx` → risolto usando `SENSOR_DELAY_NORMAL` (200 ms) + **filtro mediano a 3 campioni** in `LightTriggerRepository`.
  * Se la luce ambiente restava più bassa dopo un trigger, la vecchia baseline alta causava un loop infinito ogni 3,4 s → risolto con **ricalibrazione automatica della baseline a fine cooldown** in `LightTriggerDetector` (coperto da unit test).

### 4.4 Scoperte Empiriche di Milestone 1 & Milestone 2 (Dati per la Relazione)
* **Knowledge Base:** **7 PDF → 1.542 chunk** (`chunk_size=800`, `overlap=150`, `top_k=5`) con `paraphrase-multilingual-MiniLM-L12-v2` + cache FAISS SHA-256.
* **Latenze misurate dal Galaxy S24 reale (query `"Quali sono i pin I2C dell'Arduino Mega 2560?"`):**
  * **Edge LAN (Docker su i7-1360P, warm):** RTT **~2,60–3,13 s** (RAG ~44–218 ms, LLM ~2,25–3,01 s).
  * **Cloud Run (`europe-west1`, `min-instances=0`):** Ping `/health` **61 ms**; 1ª chiamata cold start **55,4–98,1 s** (mmap page faults GGUF 1,12 GB); chiamate a caldo **2,59–9,15 s**.
  * **Firebase AI Logic (`gemini-3.5-flash-lite`):** RTT **~3,30 s** su query fuori dominio (`"Come funziona il ponte di Wheatstone?"`).
* **Impatto della pulizia del contesto OCR su FAISS:** allegare token OCR rumorosi (`NOA25`, `OREF`, `ESET`...) alla query peggiorava il retrieval FAISS spostandolo su pagine errate del datasheet ATmega; inviare solo il `deviceLabel` pulito (`"Arduino Mega 2560"`) quando la scheda è riconosciuta ha risolto il problema (ottima osservazione ingegneristica da citare all'orale).
* **Hardware Elegoo Mega 2560 R3:** il lato frontale non stampa `"MEGA 2560"` in bianco (è sul retro), quindi `OcrContextExtractor` è stato tarato sulle serigrafie frontali ad alto contrasto (`COMMUNICATION`, `TX1-3/RX1-3`, `SDA 20`, `SCL 21`, `A8-A15`, `ELEGOO`).
* **CameraX + Compose:** `PreviewView` in modalità `PERFORMANCE` (`SurfaceView`) sbordava dentro la `Column` scorrevole → risolto con `ImplementationMode.COMPATIBLE` (`TextureView`) + `.clip(RoundedCornerShape(12.dp))`.
* **Test Offline LAN (Milestone 2 Task 10):** verificato con successo il funzionamento 100% senza internet (Tier 1 + Tier 2 su LAN) con salvataggio locale in cache Firebase RTDB e sincronizzazione automatica al ritorno online.

---

## 5. Stato Avanzamento & Prossimi Passi

### Avanzamento Milestone (Git)
1. **Milestone 0 — ✅ Completata:** repo `C:\dev\BenchMate`, specifiche, firewall 8080, Docker RAM cap, 7 PDF in `edge-service/manuals/`.
2. **Milestone 1 (`edge-cloud-v1`) — ✅ Completata:** container unico `edge-service`, 10 test `pytest` verdi, verificato in LAN e su Google Cloud Run (`europe-west1`).
3. **Milestone 2 (`v1.0` — Variante A) — ✅ Completata:** App Android MVVM completa (`BenchScreen`, `HistoryScreen`, `SettingsScreen`), 5 suite JUnit verdi (`DomainModelsTest`, `LightTriggerDetectorTest`, `OcrContextExtractorTest`, `VoiceTextNormalizerTest`, `RoutingPolicyTest`), verifica end-to-end e offline LAN su Galaxy S24.
4. **Milestone 3 (`v2.0` — Variante B su branch `serial-bridge`) — 🔜 Prossima:** Sketch `arduino-firmware/benchmate_mega.ino` sull'Elegoo Mega 2560 R3 + `windows-serial-bridge/bridge.py` (`localhost:8081` → `host.docker.internal:8081`) + routing `EDGE_SERIAL` in `edge-service` + quick-action hardware chips in Android UI + graceful fallback su Cloud Run.
5. **Milestone 4 — 🔜 Finale:** Dataset (`benchmark/queries.json` + 15–20 foto S24), Benchmark Runner Android con export CSV, esecuzione dei 4 esperimenti (con 1 query di warm-up), grafici Matplotlib (`plot_results.py`), video demo 2 min e slide/relazione.

### I 4 Esperimenti per Relazione e Orale (Milestone 4)
1. **Latenza End-to-End scomposta (Edge LAN vs. Cloud Run):** `T_remote = D_vol/BW + L_net + T_compute` su 480p / 1080p / originale (media e dev. std su 3–5 ripetizioni a caldo + analisi cold start).
2. **Riduzione Banda verso Internet:** *Naive Cloud* vs. *Mobile Filter (OpenCV + OCR)* vs. *Full 3-Tier*.
3. **Sensibilità Soglia `tau` in `{0.50, 0.65, 0.80}`:** % query risolte offline, accuratezza del routing e confronto qualità risposte Edge SLM `Qwen2.5-1.5B` vs. Cloud `gemini-3.5-flash-lite`.
4. **Loop Hardware & Energia Mobile:** round-trip `Mobile → Edge → Elegoo Mega` (ms) + confronto CPU/batteria su Android Studio Profiler (streaming continuo vs. trigger event-driven su sensore di luce).

---

## 6. Prompt Consigliato per Aprire la Nuova Chat (Milestone 3)
> *"Iniziamo la Milestone 3 (Variante B — branch `serial-bridge` con Elegoo Mega 2560 R3 via USB) seguendo `SPEC.md`, `TASKS.md`, `AGENTS.md` e `PROJECT_BLUEPRINT.md` aggiornati nel notebook."*
