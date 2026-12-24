# BenchMate — Blueprint Completo & Memoria di Progetto

Questo documento racchiude tutte le decisioni progettuali, le verifiche hardware/cloud, i risultati sperimentali preliminari e l'organizzazione del lavoro definiti e verificati fino ad oggi, per permettere di riprendere lo sviluppo in qualsiasi nuova chat senza perdere contesto.

---

## 1. Inquadramento Corso & Obiettivo Voto
* **Corso:** Mobile, Edge and Cloud Computing.
* **Tipologia scelta:** **Type A (3-Tier Architecture)** — punteggio progetto fino a **31 punti** (con soglia >= 31 = **30L** sommando Progetto, Orale e GCP Skill Badge).
* **I 5 pilastri obbligatori coperti da BenchMate:**
  1. **Mobile sensing:** CameraX (posteriore), Microfono (`SpeechRecognizer` + `TextToSpeech`) e Sensore di Luce Ambientale (`STK33F11` per trigger hands-free).
  2. **Edge computing:** PC Windows con Docker Desktop che esegue RAG locale sui PDF + inferenza LLM su CPU + (in Variante B) controllo seriale dell'Arduino Mega, confrontato direttamente con Cloud Run.
  3. **Cloud service:** Google Cloud Run (mirror 1:1 del container Edge), Firebase Realtime Database (Repair Log & Inventario), Firebase Authentication e Firebase AI Logic (Gemini Developer API per escalation fuori dominio).
  4. **Communication:** Mobile ↔ Edge (HTTP/REST su LAN/hotspot) ed Edge ↔ Cloud / Mobile ↔ Cloud (HTTPS verso Cloud Run e Firebase).
  5. **Evaluation:** Campagna sperimentale riproducibile su latenza scomposta, riduzione banda, sensibilità della soglia `tau`, latenza del loop hardware e consumo energetico mobile.

---

## 2. Come Funziona BenchMate (Flusso Utente & Demo d'Esame)
BenchMate è un assistente vocale e visivo da banco per elettronica e riparazioni, pensato per chi lavora con le mani occupate e manuali PDF tecnici lunghi (es. datasheet ATmega2560 > 400 pagine).

### Flusso passo-passo nell'app
1. **Inquadratura (CameraX Preview):** l'utente punta la fotocamera posteriore dell'S24 verso l'Arduino Mega 2560 (o altro componente) sul tavolo. Un indicatore live calcolato con **OpenCV** (varianza del Laplaciano) segnala se il frame è a fuoco (verde) o mosso (rosso).
2. **Trigger dello scatto (due modalità sempre attive):**
   * *Hands-free (sensore di luce frontale `STK33F11`):* passando la mano a 2–5 cm davanti alla parte superiore dello schermo, il calo di lux innesca una vibrazione di conferma, una pausa anti-micromosso di ~300 ms e lo scatto `ImageCapture`.
   * *Manuale:* pulsante a schermo **"Scansiona e Chiedi"** (o tasto fisico Volume) per massima affidabilità anche al buio o con una mano sola.
3. **Pre-processing On-Device (Tier 1):** OpenCV scarta foto sfocate; **ML Kit OCR** estrae le sigle serigrafate (`MEGA 2560`, `ATMEGA2560`, sigle pin) e imposta la scheda come **Contesto Attivo** in alto sullo schermo.
4. **Domanda & Contesto Attivo:** dopo lo scatto si apre il microfono (con alternativa tastiera per aule rumorose). Grazie al Contesto Attivo, l'utente può riappoggiare il telefono sul tavolo e fare domande successive senza dover tenere il telefono alzato né rifare la foto finché non cambia componente.
5. **Risposta & Escalation:** il PC Edge risponde in LAN dal RAG locale (anche offline) oppure comanda l'Arduino Mega via USB (Variante B); se la confidenza del retrieval è `< tau`, il sistema fa escalation al Cloud (Firebase AI) e sincronizza il Repair Log su Firebase Realtime Database. Il telefono legge la risposta via **Text-to-Speech** e mostra citazione PDF, rotta usata e tempi.

### Demo live all'esame (2 minuti)
* **Rete:** usare l'**hotspot dello smartphone** collegato al portatile (evitare Eduroam/Wi-Fi universitario per evitare *client isolation*). Staccare i dati mobili per 10 secondi dimostra dal vivo il funzionamento offline Mobile ↔ Edge.
* **Warm-up pre-demo:** inviare 1 query di warm-up verso Edge e Cloud Run ~1 minuto prima della demo per evitare la penalità di cold start di Cloud Run (~98 s) durante la presentazione.
* **Sequenza sul tavolo:**
  1. Inquadrare l'Arduino Mega, passare la mano davanti allo schermo (trigger luce) e chiedere a voce una specifica presente nel datasheet → risposta locale da Edge anche offline.
  2. *(Variante B)* Chiedere *"Fai lampeggiare il LED sul pin 13"* o *"Leggi la tensione su A0"* → il PC Edge comanda fisicamente l'Arduino via USB.
  3. Fare una domanda assente dai PDF (es. calcolo resistenza LED o snippet DHT22) → confidenza `< tau` → escalation automatica al Cloud (Firebase AI) + salvataggio su Firebase Realtime Database.
  4. Switch in app tra modalità *Edge* e *Cloud Run* sulla stessa query per mostrare dal vivo il confronto di latenza (~3 s Edge vs. ~9 s Cloud Run a caldo).
* **Paracadute:** tenere il terminale Docker visibile sullo schermo del portatile durante la demo e registrare un video di backup da 2 minuti.

---

## 3. Divisione dei Tier e dei Compiti

| Livello | Hardware | Responsabilità principali | Stack Tecnologico |
| --- | --- | --- | --- |
| **Tier 1 — Mobile (Device Layer)** | Samsung Galaxy S24 (`SM-S921B`, Android 17 / API 37) | Acquisizione (CameraX, Mic, Sensore Luce), filtraggio sfocatura on-device (OpenCV), OCR on-device (ML Kit), gestione Contesto Attivo, TTS, routing client, UI MVVM, Benchmark Runner | Kotlin, Jetpack Compose, MVVM, StateFlow, Coroutines, CameraX, OpenCV, ML Kit OCR, SensorManager, SpeechRecognizer/TTS, OkHttp/Retrofit, Firebase Android SDK |
| **Tier 2 — Edge (On-Premise)** | Portatile Windows 11 Pro (i7-1360P, 16 GB RAM, Iris Xe, no dGPU) | Server API Dockerizzato su LAN (100% offline-ready), indicizzazione/ricerca RAG locale su PDF, inferenza LLM compatta su CPU, decisione routing tramite soglia `tau`, telemetria tempi/payload, inoltro comandi Arduino (Variante B) | Docker Desktop su Windows, Python 3.12, FastAPI, PyMuPDF, fastembed (ONNX `paraphrase-multilingual-MiniLM-L12-v2`), FAISS, llama-cpp-python (`-DGGML_NATIVE=OFF`) + `Qwen2.5-1.5B-Instruct Q4_K_M` |
| **Bridge Hardware (Variante B)** | Host Windows 11 + Arduino Mega 2560 (USB) | Micro-servizio nativo Windows per esporre la porta seriale COMx via HTTP al container Docker (`host.docker.internal:8081`); sketch diagnostico su MCU | Python nativo Windows (`pyserial` + FastAPI su `localhost:8081`), Arduino C++ (`benchmate_mega.ino`) |
| **Tier 3 — Cloud** | Google Cloud Platform (`benchmate-518623`, `europe-west1`) | Mirror 1:1 del container Docker su Cloud Run per benchmark Edge vs. Cloud; fallback AI per query fuori dominio; auth e storage persistente sincronizzato | Google Cloud Run (`https://<YOUR_CLOUD_RUN_URL>.a.run.app/`), Artifact Registry (`benchmate-repo`), Firebase Realtime Database (`europe-west1`), Firebase Auth, Firebase AI Logic (*Gemini Developer API*) |

---

## 4. Setup Tecnico, Verifiche & Scoperte Empiriche Completate

### 4.1 Ambiente di Sviluppo (100% Windows, zero WSL manuale)
* **Scelta chiave:** si usa **Docker Desktop su Windows**, **VS Code su Windows**, **Google Cloud CLI (`gcloud`) su Windows** e **Android Studio (Rabbit 3 / 2026.2.3 Patch 1) su Windows**, evitando WSL2 manuale e `usbipd`.
* **Cartella unica:** `C:\dev\BenchMate\`.
* **Budget RAM (16 GB, ~8,7 GB occupati a riposo):** NON usare l'emulatore Android; debuggare sempre sull'S24 fisico via USB; limite RAM Docker Desktop impostato a 4–5 GB.
* **Firewall Windows:** regola inbound `BenchMate Edge 8080` attiva e verificata dal Galaxy S24 (`http://192.168.1.237:8080`).
* **Driver USB / ADB:** verificati in Gestione dispositivi (`SAMSUNG Mobile USB Composite Device`, S24 di Alfredo, `ADB Interface`).

### 4.2 Account Google Cloud, Cloud Run & Firebase (Verificati & Deployati)
* **Account:** istituzionale con **$50 di crediti** attivi.
* **GCP Project ID:** `benchmate-518623`.
* **API abilitate:** `run.googleapis.com`, `artifactregistry.googleapis.com`.
* **Artifact Registry:** `europe-west1-docker.pkg.dev/benchmate-518623/benchmate-repo/edge-service:v1`.
* **Google Cloud Run (`benchmate-edge`, `europe-west1`):**
  * **URL HTTPS:** `https://<YOUR_CLOUD_RUN_URL>.a.run.app`
  * **Configurazione:** `4 GiB RAM`, `2 vCPU`, `timeout=120s`, `min-instances=0`, `max-instances=2`, `LLM_N_THREADS=2`, `--allow-unauthenticated`.
* **Firebase:** collegato a `benchmate-518623` su piano **Blaze**.
  * **Realtime Database:** `benchmate-518623-default-rtdb.europe-west1.firebasedatabase.app`.
  * **Authentication & Firebase AI Logic (Gemini Developer API):** sbloccati, da collegare in Milestone 2 tramite Firebase Assistant.

### 4.3 Validazione Empirica Sensori Galaxy S24 (Phyphox)
* **Sensore di Prossimità (`Palm Proximity Sensor version 2`, Samsung):** **SCARTATO** — nessun evento di transizione al passaggio della mano da app terze.
* **Sensore di Luce Ambientale (`STK33F11 Light`, Sitronix, 0–60.000 lx, 0,75 mA, 5 Hz):** **PROMOSSO** — cali netti a 0 lx al passaggio della mano anche con baseline bassa (5–10 lx).
* **Algoritmo scelto:** soglia relativa adattativa su `baselineLux` (media mobile 2 s) → scatto se `baselineLux >= 5 lx` e `lux < 30%` della baseline (o `<= 2 lx`) per `>= 400 ms`, pausa `300 ms`, cooldown `3 s` + pulsante manuale sempre disponibile.

### 4.4 Risultati & Scoperte Empiriche di Milestone 1 (Edge Docker vs. Cloud Run)
* **Knowledge Base indicizzata:** **7 PDF → 1.542 chunk** (`chunk_size=800`, `overlap=150`, `top_k=5`) con `sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2` (scelto perché `intfloat/multilingual-e5-small` non è nel catalogo `fastembed`) e cache FAISS su disco.
* **Build portabile multi-stage:** `llama-cpp-python` compilato nel builder stage con `CMAKE_ARGS="-DGGML_NATIVE=OFF"` per garantire compatibilità 1:1 tra CPU Intel i7-1360P e vCPU Google Cloud Run. Modelli ONNX + GGUF + indice FAISS inclusi nell'immagine per esecuzione Edge **100% offline**.
* **Benchmark preliminare sulla query `"Quali sono i pin I2C dell'Arduino Mega 2560?"` (`tau=0.65`, `confidence=0.7789`, `route=EDGE_RAG`):**
  * **Edge PC (LAN, da PC / da Galaxy S24, warm):** RAG `44–114 ms`, LLM `2,76–3,01 s`, **Totale `2,80–3,13 s`**.
  * **Cloud Run (`europe-west1`, `min-instances=0`, 1ª chiamata a freddo):** RAG `28,15 ms`, LLM `98,03 s`, **Totale `98,06 s`** (penalità cold start + `mmap` page faults del GGUF da 1,12 GB).
  * **Cloud Run (2ª chiamata a caldo):** RAG `25,93 ms`, LLM `9,12 s`, **Totale `9,15 s`**.
  * **Takeaway chiave per relazione/orale:** già sul solo compute del container identico, l'Edge locale è **~3× più veloce** di Cloud Run a caldo (e **>30×** rispetto al cold start elastico di Cloud Run), dimostrando concretamente il trade-off dell'elastic provisioning (`min-instances=0`).
* **Determinismo & Qualità SLM 1.5B:** impostando `temperature=0.0`, le risposte si stabilizzano dalla 2ª chiamata in poi (la 1ª può differire leggermente su passaggi ambigui per differenze di accumulo float tra prefill completo e riuso KV cache in `llama.cpp`). Inoltre, `Qwen2.5-1.5B Q4_K_M` recupera correttamente le pagine del datasheet ma può leggere in modo impreciso tabelle pinout dense — ottimo dato sperimentale per confrontare accuratezza Edge SLM vs. Cloud LLM nell'Esperimento 3.

---

## 5. Stato Avanzamento & Piano Sperimentale

### Avanzamento Milestone (Git)
1. **Milestone 0 — ✅ Completata:** repo `C:\dev\BenchMate`, specifiche, firewall 8080, Docker RAM cap, 7 PDF in `edge-service/manuals/`.
2. **Milestone 1 (`edge-cloud-v1`) — ✅ Completata:** container unico `edge-service` (FastAPI + PyMuPDF + fastembed + FAISS + Qwen2.5-1.5B), 10 test `pytest` verdi, verificato in LAN (PC + S24) e deployato su Google Cloud Run (`europe-west1`).
3. **Milestone 2 (`v1.0` — Variante A) — 🔜 Prossima:** App Android completa su Galaxy S24 (CameraX + OpenCV + ML Kit + Sensore Luce + Voce + Firebase Auth/RTDB/AI Logic + switch Edge/Cloud Run).
4. **Milestone 3 (`v2.0` — Variante B su branch `serial-bridge`):** Sketch Arduino Mega + `windows-serial-bridge/bridge.py` (`localhost:8081` → `host.docker.internal:8081`) con graceful fallback.
5. **Milestone 4:** Dataset (`benchmark/queries.json` + 15–20 foto S24), esecuzione dei 4 esperimenti (con 1 query di warm-up prima delle ripetizioni steady-state) e grafici Matplotlib (`plot_results.py`).

### I 4 Esperimenti per Relazione e Orale
1. **Latenza End-to-End scomposta (Edge LAN vs. Cloud Run):** verifica pratica di `T_remote = D_vol/BW + L_net + T_compute` su 480p / 1080p / originale (media e dev. std su 3–5 ripetizioni a caldo + analisi cold start).
2. **Riduzione Banda verso Internet:** confronto *Naive Cloud* vs. *Mobile Filter (OpenCV + OCR)* vs. *Full 3-Tier*.
3. **Sensibilità Soglia `tau` in `{0.50, 0.65, 0.80}`:** % query risolte offline, accuratezza del routing e correttezza delle risposte (Edge SLM 1.5B vs. Cloud LLM).
4. **Loop Hardware & Energia Mobile:** round-trip Mobile → Edge → Arduino (ms) + confronto consumo CPU/batteria su Android Studio Profiler (streaming continuo vs. trigger event-driven su sensore di luce).

---

## 6. Come Organizzare le Nuove Chat
* **Chat 1 (Backend & Infra — Completata per Milestone 1):** `edge-service/`, Docker Desktop, Cloud Run; da riprendere per Milestone 3 (`windows-serial-bridge/` + `benchmate_mega.ino`).
* **Chat 2 (Android App — Prossima):** sviluppo incrementale di `android/` in Kotlin/Compose MVVM, integrazione CameraX/OpenCV/ML Kit/Firebase e Benchmark Runner.
* **Chat 3 (Valutazione & Orale):** analisi dei CSV raccolti dai 4 esperimenti, grafici Matplotlib, relazione e preparazione domande d'orale.
