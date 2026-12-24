from __future__ import annotations

from pathlib import Path

from llm_engine import LlmEngine, build_messages, build_rag_query, decide_route
from rag_engine import RetrievedChunk


class FakeChatBackend:
    def __init__(self, reply: str) -> None:
        self.reply = reply
        self.last_messages: list[dict[str, str]] = []

    def create_chat_completion(
        self,
        messages: list[dict[str, str]],
        max_tokens: int = 256,
        temperature: float = 0.2,
    ) -> dict:
        self.last_messages = messages
        return {"choices": [{"message": {"content": self.reply}}]}


def test_decide_route_thresholds() -> None:
    assert decide_route(confidence=0.80, tau=0.65, has_chunks=True) == "EDGE_RAG"
    assert decide_route(confidence=0.65, tau=0.65, has_chunks=True) == "EDGE_RAG"
    assert decide_route(confidence=0.64, tau=0.65, has_chunks=True) == "CLOUD_ESCALATION"
    assert decide_route(confidence=0.95, tau=0.65, has_chunks=False) == "CLOUD_ESCALATION"


def test_build_rag_query_and_messages() -> None:
    q = build_rag_query(
        question="Quali sono i pin I2C?",
        ocr_text="MEGA 2560",
        active_context="Arduino Mega 2560",
    )
    assert "MEGA 2560" in q
    assert "Arduino Mega 2560" in q

    chunks = [
        RetrievedChunk(
            pdf="arduino_mega_2560_datasheet.pdf",
            page=4,
            text="I2C pins are SDA (20) and SCL (21).",
            score=0.88,
        )
    ]
    msgs = build_messages("Quali sono i pin I2C?", chunks, ocr_text="MEGA 2560")
    assert msgs[0]["role"] == "system"
    assert "arduino_mega_2560_datasheet.pdf, p.4" in msgs[1]["content"]
    assert "MEGA 2560" in msgs[1]["content"]


def test_llm_engine_with_mock_backend() -> None:
    backend = FakeChatBackend("I pin I2C sono SDA 20 e SCL 21.")
    engine = LlmEngine(backend=backend)
    chunks = [
        RetrievedChunk(
            pdf="arduino_mega_2560_datasheet.pdf",
            page=4,
            text="I2C pins are SDA (20) and SCL (21).",
            score=0.91,
        )
    ]

    answer = engine.generate("Quali sono i pin I2C?", chunks)
    assert answer == "I pin I2C sono SDA 20 e SCL 21."
    assert engine.is_loaded is True
    assert len(backend.last_messages) == 2


def test_llm_engine_missing_model_uses_extractive_fallback(tmp_path: Path) -> None:
    engine = LlmEngine(model_path=tmp_path / "nonexistent.gguf")
    engine.load()
    assert engine.is_loaded is False

    chunks = [
        RetrievedChunk(
            pdf="hc_sr04_datasheet.pdf",
            page=1,
            text="Working Voltage DC 5V, Working Current 15mA.",
            score=0.82,
        )
    ]
    answer = engine.generate("Tensione HC-SR04?", chunks)
    assert "hc_sr04_datasheet.pdf" in answer
    assert "5V" in answer