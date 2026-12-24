from __future__ import annotations

from fastapi.testclient import TestClient

import app as app_module
from rag_engine import RetrievedChunk


class StubRagEngine:
    def __init__(self, chunks: list[RetrievedChunk]) -> None:
        self._chunks = chunks
        self.indexed_pdfs = 7
        self.indexed_chunks = 1542

    def build_index(self) -> None:
        pass

    def retrieve(self, query: str, top_k: int = 3) -> list[RetrievedChunk]:
        return self._chunks[:top_k]


class StubLlmEngine:
    def __init__(self, answer: str = "I pin I2C sono SDA 20 e SCL 21.") -> None:
        self._answer = answer
        self.is_loaded = True

    def load(self) -> None:
        pass

    def generate(self, question, chunks, ocr_text=None, active_context=None) -> str:
        return self._answer


def test_health_endpoint(monkeypatch) -> None:
    monkeypatch.setattr(app_module, "rag_engine", StubRagEngine([]))
    monkeypatch.setattr(app_module, "llm_engine", StubLlmEngine())

    with TestClient(app_module.app) as client:
        resp = client.get("/health")
        assert resp.status_code == 200
        body = resp.json()
        assert body["status"] == "ok"
        assert body["arduino_connected"] is False
        assert body["indexed_pdfs"] == 7
        assert body["indexed_chunks"] == 1542
        assert body["llm_loaded"] is True


def test_query_routes_to_edge_rag_and_measures_payload(monkeypatch) -> None:
    chunks = [
        RetrievedChunk(
            pdf="arduino_mega_2560_datasheet.pdf",
            page=4,
            text="I2C pins are SDA 20 and SCL 21.",
            score=0.87,
        )
    ]
    monkeypatch.setattr(app_module, "rag_engine", StubRagEngine(chunks))
    monkeypatch.setattr(app_module, "llm_engine", StubLlmEngine())

    with TestClient(app_module.app) as client:
        resp = client.post(
            "/api/v1/query",
            data={"question": "Pin I2C?", "ocr_text": "MEGA 2560", "tau": "0.65"},
            files={"image": ("test.jpg", b"\xff\xd8\xff\xd9" * 10, "image/jpeg")},
        )
        assert resp.status_code == 200
        body = resp.json()
        assert body["route_taken"] == "EDGE_RAG"
        assert body["confidence"] == 0.87
        assert body["sources"][0]["pdf"] == "arduino_mega_2560_datasheet.pdf"
        assert body["timings_ms"]["total"] >= 0.0
        assert body["payload_bytes"]["image"] == 40
        assert body["payload_bytes"]["request_text"] > 0


def test_query_escalates_when_below_tau(monkeypatch) -> None:
    chunks = [
        RetrievedChunk(
            pdf="hc_sr04_datasheet.pdf",
            page=1,
            text="Ultrasonic sensor.",
            score=0.42,
        )
    ]
    monkeypatch.setattr(app_module, "rag_engine", StubRagEngine(chunks))
    monkeypatch.setattr(app_module, "llm_engine", StubLlmEngine())

    with TestClient(app_module.app) as client:
        resp = client.post(
            "/api/v1/query",
            data={"question": "Resistenza per LED rosso a 5V?", "tau": "0.65"},
        )
        assert resp.status_code == 200
        body = resp.json()
        assert body["route_taken"] == "CLOUD_ESCALATION"
        assert body["timings_ms"]["llm"] == 0.0


def test_hardware_graceful_fallback() -> None:
    with TestClient(app_module.app) as client:
        resp = client.post("/api/v1/hardware", json={"command": "STATUS"})
        assert resp.status_code == 200
        body = resp.json()
        assert body["ok"] is False
        assert body["latency_ms"] >= 0.0