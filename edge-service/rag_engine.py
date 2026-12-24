from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import List


@dataclass(frozen=True)
class RetrievedChunk:
    pdf: str
    page: int
    text: str
    score: float


class RagEngine:
    """Local PDF RAG engine (PyMuPDF + fastembed ONNX + FAISS).

    Full ingestion and FAISS indexing will be implemented in Milestone 1, Task 2.
    """

    def __init__(self, manuals_dir: str | Path = "manuals") -> None:
        self.manuals_dir = Path(manuals_dir)
        self.indexed_pdfs: int = 0
        self.indexed_chunks: int = 0

    def build_index(self) -> None:
        """Scan manuals_dir and build the vector index (stub for Task 1)."""
        if self.manuals_dir.exists():
            self.indexed_pdfs = len(list(self.manuals_dir.glob("*.pdf")))
        else:
            self.indexed_pdfs = 0
        self.indexed_chunks = 0

    def retrieve(self, query: str, top_k: int = 3) -> List[RetrievedChunk]:
        """Return top-k relevant chunks with similarity scores (stub for Task 1)."""
        return []