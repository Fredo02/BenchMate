from __future__ import annotations

import os
import time
from contextlib import asynccontextmanager
from typing import Any, Literal, Optional

from fastapi import FastAPI, File, Form, UploadFile
from pydantic import BaseModel, Field

from llm_engine import LlmEngine, build_rag_query, decide_route
from rag_engine import RagEngine

SERVICE_MODE: Literal["EDGE", "CLOUD"] = (
    "CLOUD" if os.getenv("K_SERVICE") else os.getenv("BENCHMATE_MODE", "EDGE")
)
MANUALS_DIR = os.getenv("MANUALS_DIR", "manuals")
MODEL_PATH = os.getenv("LLM_MODEL_PATH")

rag_engine = RagEngine(manuals_dir=MANUALS_DIR)
llm_engine = LlmEngine(model_path=MODEL_PATH)


class HealthResponse(BaseModel):
    status: str = "ok"
    mode: Literal["EDGE", "CLOUD"]
    arduino_connected: bool
    indexed_pdfs: int
    indexed_chunks: int


class SourceItem(BaseModel):
    pdf: str
    page: int
    score: float


class TimingsMs(BaseModel):
    rag: float
    llm: float
    serial: float
    total: float


class QueryResponse(BaseModel):
    answer: str
    route_taken: Literal["EDGE_RAG", "EDGE_SERIAL", "CLOUD_ESCALATION"]
    confidence: float
    sources: list[SourceItem] = Field(default_factory=list)
    timings_ms: TimingsMs


class HardwareRequest(BaseModel):
    command: str


class HardwareResponse(BaseModel):
    ok: bool
    raw_response: dict[str, Any]
    latency_ms: float


@asynccontextmanager
async def lifespan(_: FastAPI):
    rag_engine.build_index()
    llm_engine.load()
    yield


app = FastAPI(
    title="BenchMate Edge/Cloud Service",
    version="0.1.0",
    lifespan=lifespan,
)


@app.get("/health", response_model=HealthResponse)
async def health() -> HealthResponse:
    return HealthResponse(
        status="ok",
        mode=SERVICE_MODE,
        arduino_connected=False,
        indexed_pdfs=rag_engine.indexed_pdfs,
        indexed_chunks=rag_engine.indexed_chunks,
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

    t_rag_start = time.perf_counter()
    rag_query = build_rag_query(
        question=question, ocr_text=ocr_text, active_context=active_context
    )
    chunks = rag_engine.retrieve(rag_query)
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
    )


@app.post("/api/v1/hardware", response_model=HardwareResponse)
async def hardware(req: HardwareRequest) -> HardwareResponse:
    t_start = time.perf_counter()
    latency_ms = (time.perf_counter() - t_start) * 1000.0
    return HardwareResponse(
        ok=False,
        raw_response={"error": "Arduino serial bridge not configured (Variant A mode)."},
        latency_ms=round(latency_ms, 2),
    )


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8080"))
    uvicorn.run("app:app", host="0.0.0.0", port=port)