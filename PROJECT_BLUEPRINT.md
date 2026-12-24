Questo documento racchiude tutte le decisioni progettuali, le verifiche hardware/cloud, i risultati sperimentali preliminari e l'organizzazione del lavoro definiti in fase di progettazione, per permettere di riprendere lo sviluppo in qualsiasi nuova chat senza perdere contesto.

\-------------------------------------------------------------------------------- 

## 1\. Inquadramento Corso &amp; Obiettivo Voto

* **Corso:** Mobile, Edge and Cloud Computing.
* **Tipologia scelta:** **Type A (3-Tier Architecture)** — punteggio progetto fino a **31 punti** (con soglia &gt;= 31 = **30L** sommando Progetto, Orale e GCP Skill Badge).
* **I 5 pilastri obbligatori coperti da BenchMate:**
  1. **Mobile sensing:** CameraX (posteriore), Microfono (`SpeechRecognizer` \+ `TextToSpeech`) e Sensore di Luce Ambientale (`STK33F11` per trigger hands-free).
  2. **Edge computing:** PC Windows con Docker Desktop che esegue RAG locale sui PDF + inferenza LLM su CPU + (in Variante B) controllo seriale dell'Arduino Mega, confrontato direttamente con Cloud Run.
  3. **Cloud service:** Google Cloud Run (mirror 1:1 del container Edge), Firebase Realtime Database (Repair Log &amp; Inventario), Firebase Authentication e Firebase AI Logic (Gemini Developer API per escalation fuori dominio).
  4. **Communication:** `Mobile ↔ Edge` (HTTP/REST su LAN/hotspot) ed `Edge ↔ Cloud` / `Mobile ↔ Cloud` (HTTPS verso Cloud Run e Firebase).
  5. **Evaluation:** Campagna sperimentale riproducibile su latenza scomposta, riduzione banda, sensibilità della soglia `tau`, latenza del loop hardware e consumo energetico mobile.

\-------------------------------------------------------------------------------- 

## 2\. Come Funziona BenchMate (Flusso Utente &amp; Demo d'Esame)

BenchMate è un assistente vocale e visivo da banco per elettronica e riparazioni, pensato per chi lavora con le mani occupate e manuali PDF tecnici lunghi (es. datasheet ATmega2560 &gt; 400 pagine).

### Flusso passo-passo nell'app

1. **Inquadratura (CameraX Preview):** l'utente punta la fotocamera posteriore dell'S24 verso l'Arduino Mega 2560 (o altro componente) sul tavolo. Un indicatore live calcolato con **OpenCV** (varianza del Laplaciano) segnala se il frame è a fuoco (verde) o mosso (rosso).
2. **Trigger dello scatto (due modalità sempre attive):**
  * *Hands-free (sensore di luce frontale* *STK33F11* *):* passando la mano a 2–5 cm davanti alla parte superiore dello schermo, il calo di lux innesca una vibrazione di conferma, una pausa anti-micromosso di \~300 ms e lo scatto `ImageCapture`.
  * *Manuale:* pulsante a schermo **"Scansiona e Chiedi"** (o tasto fisico Volume) per massima affidabilità anche al buio o con una mano sola.
3. **Pre-processing On-Device (Tier 1):** OpenCV scarta foto sfocate; **ML Kit OCR** estrae le sigle serigrafate (`MEGA 2560`, `ATMEGA2560`, sigle pin) e imposta la scheda come **Contesto Attivo** in alto sullo schermo.
4. **Domanda &amp; Contesto Attivo:** dopo lo scatto si apre il microfono (con alternativa tastiera per aule rumorose). Grazie al Contesto Attivo, l'utente può riappoggiare il telefono sul tavolo e fare domande successive senza dover tenere il telefono alzato né rifare la foto finché non cambia componente.
5. **Risposta &amp; Escalation:** il PC Edge risponde in LAN dal RAG locale (anche offline) oppure comanda l'Arduino Mega via USB (Variante B); se la confidenza del retrieval è `&lt; tau`, il sistema fa escalation al Cloud (Firebase AI) e sincronizza il Repair Log su Firebase Realtime Database. Il telefono legge la risposta via **Text-to-Speech** e mostra citazione PDF, rotta usata e tempi.

### Demo live all'esame (2 minuti)

* **Rete:** usare l'**hotspot dello smartphone** collegato al portatile (evitare Eduroam/Wi-Fi universitario per evitare *client isolation*). Staccare i dati mobili per 10 secondi dimostra dal vivo il funzionamento offline `Mobile ↔ Edge`.
* **Sequenza sul tavolo:**
  1. Inquadrare l'Arduino Mega, passare la mano davanti allo schermo (trigger luce) e chiedere a voce una specifica presente nel datasheet (es. *"Quali pin gestiscono I2C su questa scheda?"*) → risposta locale da Edge anche offline.
  2. *(Variante B)* Chiedere *"Fai lampeggiare il LED sul pin 13"* o *"Leggi la tensione su A0"* → il PC Edge comanda fisicamente l'Arduino via USB.
  3. Fare una domanda assente dai PDF (es. calcolo resistenza LED o snippet DHT22) → confidenza `&lt; tau` → escalation automatica al Cloud (Firebase AI) + salvataggio su Firebase Realtime Database.
  4. Switch in app tra modalità *Edge* e *Cloud Run* sulla stessa query per mostrare dal vivo il confronto di latenza.
* **Paracadute:** tenere il terminale Docker visibile sullo schermo del portatile durante la demo e registrare un video di backup da 2 minuti.

\-------------------------------------------------------------------------------- 

## 3\. Divisione dei Tier e dei Compiti

| Livello                            | Hardware                                                         | Responsabilità principali                                                                                                                                                                               | Stack Tecnologico                                                                                                                                                     |
| ---------------------------------- | ---------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Tier 1 — Mobile (Device Layer)** | Samsung Galaxy S24 (`SM-S921B`, Android 17 / API 37)             | Acquisizione (CameraX, Mic, Sensore Luce), filtraggio sfocatura on-device (OpenCV), OCR on-device (ML Kit), gestione Contesto Attivo, TTS, routing client, UI MVVM, Benchmark Runner                    | Kotlin, Jetpack Compose, MVVM, `StateFlow`, Coroutines, CameraX, OpenCV, ML Kit OCR, `SensorManager`, `SpeechRecognizer`/`TTS`, OkHttp/Retrofit, Firebase Android SDK |
| **Tier 2 — Edge (On-Premise)**     | Portatile Windows 11 Pro (i7-1360P, 16 GB RAM, Iris Xe, no dGPU) | Server API Dockerizzato su LAN, indicizzazione/ricerca RAG locale su PDF, inferenza LLM compatta su CPU, decisione routing tramite soglia `tau`, telemetria tempi, inoltro comandi Arduino (Variante B) | Docker Desktop su Windows, Python 3.12, FastAPI, `PyMuPDF` (`fitz`), `fastembed` (ONNX), `FAISS`, `llama-cpp-python` \+ GGUF `Q4_K_M` (`Qwen2.5-1.5B` o `Gemma-3-1B`) |
| **Bridge Hardware (Variante B)**   | Host Windows 11 + Arduino Mega 2560 (USB)                        | Micro-servizio nativo Windows per esporre la porta seriale `COMx` via HTTP al container Docker (`host.docker.internal:8081`); sketch diagnostico su MCU                                                 | Python nativo Windows (`pyserial` \+ `FastAPI` su `localhost:8081`), Arduino C++ (`benchmate_mega.ino`)                                                               |
| **Tier 3 — Cloud**                 | Google Cloud Platform (`benchmate-518623`, `europe-west1`)       | Mirror 1:1 del container Docker su Cloud Run per benchmark Edge vs. Cloud; fallback AI per query fuori dominio; auth e storage persistente sincronizzato                                                | Google Cloud Run, Artifact Registry (`benchmate-repo`), Firebase Realtime Database (`europe-west1`), Firebase Auth, Firebase AI Logic (*Gemini Developer API*)        |

\-------------------------------------------------------------------------------- 

## 4\. Setup Tecnico &amp; Verifiche già Completate

### 4.1 Ambiente di Sviluppo (100% Windows, zero WSL manuale)

* **Scelta chiave:** si usa **Docker Desktop su Windows**, **VS Code su Windows** e **Android Studio (Rabbit 3 / 2026.2.3 Patch 1) su Windows**, evitando WSL2 manuale e `usbipd`.
* **Cartella unica:** `C:\dev\BenchMate\`.
* **Budget RAM (16 GB, \~8,7 GB occupati a riposo):** NON usare l'emulatore Android; debuggare sempre sull'S24 fisico via USB; impostare limite RAM in Docker Desktop a 4–5 GB.
* **Firewall Windows (da eseguire una volta da PowerShell Admin):**

```
New-NetFirewallRule -DisplayName "BenchMate Edge 8080" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow

```

* **Driver USB / ADB:** già verificati in Gestione dispositivi (`SAMSUNG Mobile USB Composite Device`, `S24 di Alfredo`, `ADB Interface`).

### 4.2 Account Google Cloud &amp; Firebase (già verificati)

* **Account:** istituzionale con **$50 di crediti** attivi.
* **GCP Project ID:** `benchmate-518623`.
* **API abilitate:** `run.googleapis.com`, `artifactregistry.googleapis.com`.
* **Artifact Registry:** `benchmate-repo` (Docker, standard, `europe-west1`).
* **Firebase:** collegato a `benchmate-518623` su piano **Blaze** (quote gratuite attive + copertura crediti).
  * **Realtime Database:** creato in `europe-west1` (istanza `benchmate-518623-default-rtdb`, host `benchmate-518623-default-rtdb.europe-west1.firebasedatabase.app`).
  * **Authentication &amp; Firebase AI Logic (Gemini Developer API):** sbloccati, da attivare appena creiamo il progetto Android (`com.benchmate.app`) tramite Firebase Assistant in Android Studio.

### 4.3 Validazione Empirica Sensori Galaxy S24 (Phyphox)

Test reali eseguiti sul dispositivo fisico `SM-S921B` (Android 17) prima di scrivere codice (materiale utile anche per la relazione):

* **Sensore di Prossimità (** **Palm Proximity Sensor version 2** **, Samsung, range 5 cm, on-change):** **SCARTATO**. In due test (17,62 s e 17,79 s) ha emesso solo il campione iniziale a `5,0 cm` senza alcuna transizione al passaggio della mano (sensore pensato per chiamate/contatto viso, non gesture a distanza da app terze).
* **Sensore di Luce Ambientale (** **STK33F11 Light** **, Sitronix, 0–60.000 lx, ris. 1 lx, 0,75 mA, 200 ms nominale / fino a 40 ms nelle transizioni):** **PROMOSSO**. Anche in stanza quasi buia (baseline 5–10 lx, media 7,28 lx, mediana 7,00 lx), entrambi i passaggi della mano sopra la parte alta del display hanno prodotto cali netti a `0 lx` (durate 1,16 s e 1,72 s).
* **Algoritmo scelto:** soglia relativa adattativa su `baselineLux` (media mobile 2 s) → scatto se `baselineLux &gt;= 5 lx` e lux `&lt; 30%` della baseline (o `&lt;= 2 lx`) per `&gt;= 400 ms`, pausa `300 ms`, cooldown `3 s` \+ pulsante manuale sempre disponibile.

\-------------------------------------------------------------------------------- 

## 5\. Struttura del Lavoro &amp; Piano Sperimentale

### Strategia Incrementale (Git)

1. **Milestone 0:** Cartella `C:\dev\BenchMate`, file di specifica, firewall porta `8080`, raccolta dei 4–5 PDF in `edge-service/manuals/`.
2. **Milestone 1:** Sviluppo container unico `edge-service` (FastAPI + RAG + LLM CPU), test su Docker Desktop e deploy immediato su Google Cloud Run.
3. **Milestone 2 (** **v1.0** **— Variante A):** App Android completa su Galaxy S24 (CameraX + OpenCV + ML Kit + Sensore Luce + Voce + Firebase Auth/RTDB/AI Logic + switch Edge/Cloud Run).
4. **Milestone 3 (** **v2.0** **— Variante B su branch** **serial-bridge** **):** Sketch Arduino Mega + `windows-serial-bridge/bridge.py` (`localhost:8081` → `host.docker.internal:8081`) con graceful fallback.
5. **Milestone 4:** Creazione dataset (`benchmark/queries.json` \+ 15–20 foto S24), esecuzione dei 4 esperimenti e generazione grafici Matplotlib (`plot_results.py`).

### Dataset di Valutazione (da creare in `benchmark/`)

* **Knowledge Base (** **edge-service/manuals/** **):** datasheet ATmega2560, pinout/scheda Arduino Mega 2560 + 2–3 manuali PDF di altri dispositivi domestici (per rendere realistico il retrieval vettoriale).
* **Foto (** **benchmark/images/** **):** 10–12 foto nitide dell'Arduino Mega (480p, 1080p, originale) + 5–6 foto volutamente sfocate/buie (per testare il filtro OpenCV).
* **Query (** **benchmark/queries.json** **):** 30–40 casi etichettati con ground truth (15 In-Domain dai PDF, 10 Out-of-Domain per escalation Cloud, 5–10 comandi Hardware Variante B).

### I 4 Esperimenti per Relazione e Orale

1. **Latenza End-to-End scomposta (Edge LAN vs. Cloud Run):** verifica pratica di `T_remote = D_vol/BW + L_net + T_compute` su 480p / 1080p / originale (media e dev. std su 3–5 ripetizioni).
2. **Riduzione Banda verso Internet:** confronto *Naive Cloud* vs. *Mobile Filter (OpenCV + OCR)* vs. *Full 3-Tier*.
3. **Sensibilità Soglia** **tau** **in** **{0.50, 0.65, 0.80}** **:** % query risolte offline, accuratezza del routing e correttezza delle risposte (Edge SLM vs. Cloud LLM).
4. **Loop Hardware &amp; Energia Mobile:** round-trip `Mobile → Edge → Arduino` (ms) + confronto consumo CPU/batteria su Android Studio Profiler (streaming continuo vs. trigger event-driven su sensore di luce).

\-------------------------------------------------------------------------------- 

## 6\. Come Organizzare le Nuove Chat

* **Chat 1 (Backend &amp; Infra):** sviluppo e debug di `edge-service/`, Docker Desktop, deploy su Cloud Run e (poi) `windows-serial-bridge/` \+ `benchmate_mega.ino`.
* **Chat 2 (Android App):** sviluppo incrementale di `android/` in Kotlin/Compose MVVM, integrazione CameraX/OpenCV/ML Kit/Firebase e Benchmark Runner.
* **Chat 3 (Valutazione &amp; Orale):** analisi dei CSV raccolti dai 4 esperimenti, grafici Matplotlib, relazione e preparazione domande d'orale.