# Stage 1: build Python dependencies (including portable CPU llama-cpp-python)
FROM python:3.12-slim AS builder

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    CMAKE_ARGS="-DGGML_NATIVE=OFF"

RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential \
    cmake \
    && rm -rf /var/lib/apt/lists/*

RUN python -m venv /opt/venv
ENV PATH="/opt/venv/bin:$PATH"

COPY requirements.txt .
RUN pip install --no-cache-dir --upgrade pip && \
    pip install --no-cache-dir \
    --extra-index-url https://abetlen.github.io/llama-cpp-python/whl/cpu \
    -r requirements.txt

# Stage 2: slim runtime image (1:1 Edge PC & Google Cloud Run parity)
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PATH="/opt/venv/bin:$PATH" \
    PORT=8080 \
    HF_HUB_DISABLE_XET=1 \
    FASTEMBED_CACHE_PATH=/app/fastembed_cache \
    LLM_MODEL_PATH=/app/models/qwen2.5-1.5b-instruct-q4_k_m.gguf

WORKDIR /app

# OpenMP & C++ runtime required by faiss-cpu and llama-cpp-python
RUN apt-get update && apt-get install -y --no-install-recommends \
    libgomp1 \
    libstdc++6 \
    && rm -rf /var/lib/apt/lists/*

COPY --from=builder /opt/venv /opt/venv

# Pre-download ONNX embedding model at build time (enables 100% offline Edge runtime)
RUN python -c "from fastembed import TextEmbedding; TextEmbedding('sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2', cache_dir='/app/fastembed_cache')"

COPY app.py rag_engine.py llm_engine.py ./
COPY manuals/ ./manuals/
COPY faiss_index/ ./faiss_index/
COPY models/ ./models/

EXPOSE 8080

CMD ["sh", "-c", "uvicorn app:app --host 0.0.0.0 --port ${PORT:-8080}"]