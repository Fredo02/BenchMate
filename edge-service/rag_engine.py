from __future__ import annotations

import hashlib
import json
import os
import re
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Iterable, List, Protocol

import faiss
import pymupdf
import numpy as np


@dataclass(frozen=True)
class ChunkRecord:
    pdf: str
    page: int
    text: str


@dataclass(frozen=True)
class RetrievedChunk:
    pdf: str
    page: int
    text: str
    score: float


class EmbedderProtocol(Protocol):
    """Minimal interface for text embedders (allows fast mocking in unit tests)."""

    def embed_passages(self, texts: list[str]) -> np.ndarray: ...
    def embed_query(self, query: str) -> np.ndarray: ...


class FastEmbedAdapter:
    """ONNX-based CPU embedder backed by fastembed."""

    def __init__(self, model_name: str) -> None:
        from fastembed import TextEmbedding

        self.model_name = model_name
        cache_dir = os.getenv("FASTEMBED_CACHE_PATH")
        self._model = TextEmbedding(model_name=model_name, cache_dir=cache_dir)

    def embed_passages(self, texts: list[str]) -> np.ndarray:
        vectors = list(self._model.embed(texts))
        return np.ascontiguousarray(np.asarray(vectors, dtype=np.float32))

    def embed_query(self, query: str) -> np.ndarray:
        vectors = list(self._model.embed([query]))
        return np.ascontiguousarray(np.asarray(vectors, dtype=np.float32))


def chunk_text(text: str, chunk_size: int = 800, overlap: int = 150) -> list[str]:
    """Normalize whitespace and split text into overlapping character chunks."""
    if chunk_size <= 0:
        raise ValueError("chunk_size must be positive")
    if overlap < 0 or overlap >= chunk_size:
        raise ValueError("overlap must be >= 0 and < chunk_size")

    cleaned = re.sub(r"\s+", " ", text).strip()
    if not cleaned:
        return []
    if len(cleaned) <= chunk_size:
        return [cleaned]

    chunks: list[str] = []
    step = chunk_size - overlap
    start = 0
    while start < len(cleaned):
        end = start + chunk_size
        chunk = cleaned[start:end].strip()
        if chunk:
            chunks.append(chunk)
        if end >= len(cleaned):
            break
        start += step
    return chunks


class RagEngine:
    """Local PDF RAG engine using PyMuPDF + fastembed (ONNX) + FAISS."""

    def __init__(
        self,
        manuals_dir: str | Path = "manuals",
        index_dir: str | Path = "faiss_index",
        model_name: str | None = None,
        chunk_size: int = 800,
        overlap: int = 150,
        embedder: EmbedderProtocol | None = None,
    ) -> None:
        self.manuals_dir = Path(manuals_dir)
        self.index_dir = Path(index_dir)
        self.model_name = model_name or os.getenv(
            "EMBEDDING_MODEL", "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"
        )
        self.chunk_size = chunk_size
        self.overlap = overlap
        self._embedder = embedder

        self._index: faiss.IndexFlatIP | None = None
        self._chunks: list[ChunkRecord] = []
        self.indexed_pdfs: int = 0
        self.indexed_chunks: int = 0

    def _get_embedder(self) -> EmbedderProtocol:
        if self._embedder is None:
            self._embedder = FastEmbedAdapter(self.model_name)
        return self._embedder

    def _list_pdfs(self) -> list[Path]:
        if not self.manuals_dir.exists():
            return []
        return sorted(self.manuals_dir.glob("*.pdf"))

    def _compute_fingerprint(self, pdf_paths: Iterable[Path]) -> str:
        payload = {
            "model_name": self.model_name,
            "chunk_size": self.chunk_size,
            "overlap": self.overlap,
            "files": [(p.name, p.stat().st_size) for p in pdf_paths],
        }
        raw = json.dumps(payload, sort_keys=True).encode("utf-8")
        return hashlib.sha256(raw).hexdigest()

    def _extract_chunks_from_pdfs(self, pdf_paths: list[Path]) -> list[ChunkRecord]:
        records: list[ChunkRecord] = []
        for pdf_path in pdf_paths:
            with pymupdf.open(pdf_path) as doc:
                for page_num, page in enumerate(doc, start=1):
                    page_text = page.get_text("text") or ""
                    for piece in chunk_text(
                        page_text, chunk_size=self.chunk_size, overlap=self.overlap
                    ):
                        records.append(
                            ChunkRecord(pdf=pdf_path.name, page=page_num, text=piece)
                        )
        return records

    def _try_load_cache(self, expected_fingerprint: str) -> bool:
        index_file = self.index_dir / "index.faiss"
        meta_file = self.index_dir / "meta.json"
        if not (index_file.exists() and meta_file.exists()):
            return False

        try:
            meta = json.loads(meta_file.read_text(encoding="utf-8"))
            if meta.get("fingerprint") != expected_fingerprint:
                return False
            self._index = faiss.read_index(str(index_file))
            self._chunks = [ChunkRecord(**c) for c in meta["chunks"]]
            self.indexed_pdfs = int(meta["indexed_pdfs"])
            self.indexed_chunks = len(self._chunks)
            return True
        except Exception:
            return False

    def _save_cache(self, fingerprint: str) -> None:
        if self._index is None:
            return
        self.index_dir.mkdir(parents=True, exist_ok=True)
        faiss.write_index(self._index, str(self.index_dir / "index.faiss"))
        meta = {
            "fingerprint": fingerprint,
            "indexed_pdfs": self.indexed_pdfs,
            "chunks": [asdict(c) for c in self._chunks],
        }
        (self.index_dir / "meta.json").write_text(
            json.dumps(meta, ensure_ascii=False), encoding="utf-8"
        )

    def build_index(self, force_rebuild: bool = False) -> None:
        """Ingest PDFs from manuals_dir and build (or load cached) FAISS index."""
        pdf_paths = self._list_pdfs()
        self.indexed_pdfs = len(pdf_paths)

        if not pdf_paths:
            self._index = None
            self._chunks = []
            self.indexed_chunks = 0
            return

        fingerprint = self._compute_fingerprint(pdf_paths)
        if not force_rebuild and self._try_load_cache(fingerprint):
            return

        records = self._extract_chunks_from_pdfs(pdf_paths)
        self._chunks = records
        self.indexed_chunks = len(records)

        if not records:
            self._index = None
            return

        embedder = self._get_embedder()
        embeddings = embedder.embed_passages([r.text for r in records])
        embeddings = np.ascontiguousarray(embeddings, dtype=np.float32)
        faiss.normalize_L2(embeddings)

        dim = embeddings.shape[1]
        index = faiss.IndexFlatIP(dim)
        index.add(embeddings)
        self._index = index

        self._save_cache(fingerprint)

    def retrieve(self, query: str, top_k: int = 3) -> List[RetrievedChunk]:
        """Return top-k relevant chunks with cosine similarity scores in [0, 1]."""
        if self._index is None or not self._chunks or not query.strip():
            return []

        k = min(top_k, len(self._chunks))
        embedder = self._get_embedder()
        q_vec = embedder.embed_query(query)
        q_vec = np.ascontiguousarray(q_vec, dtype=np.float32)
        if q_vec.ndim == 1:
            q_vec = q_vec.reshape(1, -1)
        faiss.normalize_L2(q_vec)

        scores, indices = self._index.search(q_vec, k)
        results: list[RetrievedChunk] = []
        for score, idx in zip(scores[0], indices[0]):
            if idx < 0 or idx >= len(self._chunks):
                continue
            record = self._chunks[int(idx)]
            clamped_score = float(max(0.0, min(1.0, score)))
            results.append(
                RetrievedChunk(
                    pdf=record.pdf,
                    page=record.page,
                    text=record.text,
                    score=clamped_score,
                )
            )
        return results