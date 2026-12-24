from __future__ import annotations

import os
import time
from contextlib import asynccontextmanager
from typing import Any, Literal, Optional

import httpx
from fastapi import FastAPI, File, Form, UploadFile
from pydantic import BaseModel, Field

from llm_engine import LlmEngine, build_rag_query, decide_route
from rag_engine import RagEngine

SERVICE_MODE: Literal["EDGE", "CLOUD"] = (
    "CLOUD" if os.getenv("K_SERVICE") else os.getenv("BENCHMATE_MODE", "EDGE")
)
MANUALS_DIR = os.getenv("MANUALS_DIR", "manuals")
MODEL_PATH = os.getenv("LLM_MODEL_PATH")
ARDUINO_BRIDGE_URL = os.getenv("ARDUINO_BRIDGE_URL", "").rstrip("/")
BRIDGE_TIMEOUT_S = 1.5

rag_engine = RagEngine(manuals_dir=MANUALS_DIR)
llm_engine = LlmEngine(model_path=MODEL_PATH)


class HealthResponse(BaseModel):
    status: str = "ok"
    mode: Literal["EDGE", "CLOUD"]
    arduino_connected: bool
    indexed_pdfs: int
    indexed_chunks: int
    llm_loaded: bool


class SourceItem(BaseModel):
    pdf: str
    page: int
    score: float


class TimingsMs(BaseModel):
    rag: float
    llm: float
    serial: float
    total: float


class PayloadBytes(BaseModel):
    request_text: int
    image: int


class QueryResponse(BaseModel):
    answer: str
    route_taken: Literal["EDGE_RAG", "EDGE_SERIAL", "CLOUD_ESCALATION"]
    confidence: float
    sources: list[SourceItem] = Field(default_factory=list)
    timings_ms: TimingsMs
    payload_bytes: PayloadBytes


class HardwareRequest(BaseModel):
    command: str


class HardwareResponse(BaseModel):
    ok: bool
    raw_response: dict[str, Any]
    latency_ms: float


async def check_arduino_bridge() -> bool:
    """Return True only if ARDUINO_BRIDGE_URL is configured and reachable."""
    if not ARDUINO_BRIDGE_URL:
        return False
    try:
        async with httpx.AsyncClient(timeout=BRIDGE_TIMEOUT_S) as client:
            resp = await client.get(f"{ARDUINO_BRIDGE_URL}/health")
            return resp.status_code == 200 and bool(resp.json().get("connected", False))
    except Exception:
        return False


@asynccontextmanager
async def lifespan(_: FastAPI):
    rag_engine.build_index()
    llm_engine.load()
    yield


app = FastAPI(
    title="BenchMate Edge/Cloud Service",
    version="0.2.0",
    lifespan=lifespan,
)


@app.get("/health", response_model=HealthResponse)
async def health() -> HealthResponse:
    arduino_ok = await check_arduino_bridge()
    return HealthResponse(
        status="ok",
        mode=SERVICE_MODE,
        arduino_connected=arduino_ok,
        indexed_pdfs=rag_engine.indexed_pdfs,
        indexed_chunks=rag_engine.indexed_chunks,
        llm_loaded=llm_engine.is_loaded,
    )


@app.post("/api/v1/query", response_model=QueryResponse)
async def query(
    question: str = Form(...),
    ocr_text: Optional[str] = Form(None),
    active_context: Optional[str] = Form(None),
    tau: float = Form(0.65),
    image: Optional[UploadFile] = File(None),
) -> QueryResponse:
    t_start = time.perf_counter()

    image_bytes = len(await image.read()) if image is not None else 0
    text_bytes = sum(
        len(s.encode("utf-8"))
        for s in (question, ocr_text or "", active_context or "")
    )

    t_rag_start = time.perf_counter()
    rag_query = build_rag_query(
        question=question, ocr_text=ocr_text, active_context=active_context
    )
    chunks = rag_engine.retrieve(rag_query, top_k=5)
    rag_ms = (time.perf_counter() - t_rag_start) * 1000.0

    confidence = max((c.score for c in chunks), default=0.0)
    llm_ms = 0.0
    serial_ms = 0.0

    route_taken = decide_route(
        confidence=confidence, tau=tau, has_chunks=bool(chunks)
    )

    if route_taken == "EDGE_RAG":
        t_llm_start = time.perf_counter()
        answer = llm_engine.generate(
            question=question,
            chunks=chunks,
            ocr_text=ocr_text,
            active_context=active_context,
        )
        llm_ms = (time.perf_counter() - t_llm_start) * 1000.0
    else:
        answer = "Confidence below threshold tau; escalate to Cloud AI."

    total_ms = (time.perf_counter() - t_start) * 1000.0

    return QueryResponse(
        answer=answer,
        route_taken=route_taken,
        confidence=round(confidence, 4),
        sources=[
            SourceItem(pdf=c.pdf, page=c.page, score=round(c.score, 4))
            for c in chunks
        ],
        timings_ms=TimingsMs(
            rag=round(rag_ms, 2),
            llm=round(llm_ms, 2),
            serial=round(serial_ms, 2),
            total=round(total_ms, 2),
        ),
        payload_bytes=PayloadBytes(
            request_text=text_bytes,
            image=image_bytes,
        ),
    )


@app.post("/api/v1/hardware", response_model=HardwareResponse)
async def hardware(req: HardwareRequest) -> HardwareResponse:
    t_start = time.perf_counter()
    if not ARDUINO_BRIDGE_URL:
        latency_ms = (time.perf_counter() - t_start) * 1000.0
        return HardwareResponse(
            ok=False,
            raw_response={"error": "Arduino serial bridge not configured (Variant A mode)."},
            latency_ms=round(latency_ms, 2),
        )

    try:
        async with httpx.AsyncClient(timeout=BRIDGE_TIMEOUT_S) as client:
            resp = await client.post(
                f"{ARDUINO_BRIDGE_URL}/command",
                json={"command": req.command},
            )
            data = resp.json()
            ok = resp.status_code == 200 and bool(data.get("ok", True))
    except Exception as exc:
        data = {"error": f"Arduino serial bridge unreachable: {exc}"}
        ok = False

    latency_ms = (time.perf_counter() - t_start) * 1000.0
    return HardwareResponse(
        ok=ok,
        raw_response=data,
        latency_ms=round(latency_ms, 2),
    )


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8080"))
    uvicorn.run("app:app", host="0.0.0.0", port=port)