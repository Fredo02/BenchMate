from __future__ import annotations

from pathlib import Path

import pymupdf
import numpy as np
import pytest

from rag_engine import RagEngine, chunk_text


class FakeKeywordEmbedder:
    """Deterministic lightweight embedder for fast offline unit tests."""

    VOCAB = ("arduino", "i2c", "sda", "scl", "pwm", "ultrasonic", "l298n", "voltage")

    def __init__(self) -> None:
        self.passage_calls = 0

    def _encode(self, text: str) -> np.ndarray:
        lower = text.lower()
        vec = np.array([1.0 if kw in lower else 0.0 for kw in self.VOCAB], dtype=np.float32)
        if np.linalg.norm(vec) == 0.0:
            vec[0] = 0.01  # avoid zero vector
        return vec

    def embed_passages(self, texts: list[str]) -> np.ndarray:
        self.passage_calls += 1
        return np.ascontiguousarray(np.vstack([self._encode(t) for t in texts]), dtype=np.float32)

    def embed_query(self, query: str) -> np.ndarray:
        return np.ascontiguousarray(self._encode(query).reshape(1, -1), dtype=np.float32)


def _create_sample_pdf(path: Path, pages: list[str]) -> None:
    doc = pymupdf.open()
    for content in pages:
        page = doc.new_page()
        page.insert_text((72, 72), content)
    doc.save(path)
    doc.close()


def test_chunk_text_overlap_and_validation() -> None:
    assert chunk_text("   \n\t  ") == []
    assert chunk_text("short text", chunk_size=100, overlap=20) == ["short text"]

    long_text = "A" * 250
    chunks = chunk_text(long_text, chunk_size=100, overlap=20)
    assert len(chunks) == 3
    assert len(chunks[0]) == 100

    with pytest.raises(ValueError):
        chunk_text("abc", chunk_size=50, overlap=50)


def test_pdf_ingestion_and_faiss_retrieval(tmp_path: Path) -> None:
    manuals_dir = tmp_path / "manuals"
    index_dir = tmp_path / "faiss_index"
    manuals_dir.mkdir()

    _create_sample_pdf(
        manuals_dir / "mega.pdf",
        pages=[
            "Arduino Mega 2560 has I2C communication on pins SDA 20 and SCL 21.",
            "Arduino Mega supports PWM output on pins 2 to 13 and 44 to 46.",
        ],
    )
    _create_sample_pdf(
        manuals_dir / "sensor.pdf",
        pages=["HC-SR04 ultrasonic distance sensor operates at 5V voltage."],
    )

    embedder = FakeKeywordEmbedder()
    engine = RagEngine(manuals_dir=manuals_dir, index_dir=index_dir, embedder=embedder)
    engine.build_index()

    assert engine.indexed_pdfs == 2
    assert engine.indexed_chunks == 3
    assert embedder.passage_calls == 1

    results = engine.retrieve("Quali sono i pin I2C SDA SCL su Arduino?", top_k=2)
    assert len(results) == 2
    assert results[0].pdf == "mega.pdf"
    assert results[0].page == 1
    assert results[0].score > 0.9

    # Second build should load from disk cache without re-embedding
    engine_cached = RagEngine(manuals_dir=manuals_dir, index_dir=index_dir, embedder=embedder)
    engine_cached.build_index()
    assert embedder.passage_calls == 1
    assert engine_cached.indexed_chunks == 3