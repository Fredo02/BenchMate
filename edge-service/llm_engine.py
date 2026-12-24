from __future__ import annotations

from pathlib import Path
from typing import Sequence

from rag_engine import RetrievedChunk


class LlmEngine:
    """CPU-only local GGUF LLM wrapper via llama-cpp-python.

    Full model loading and generation will be implemented in Milestone 1, Task 3.
    """

    def __init__(self, model_path: str | Path | None = None) -> None:
        self.model_path = Path(model_path) if model_path else None
        self.is_loaded: bool = False

    def load(self) -> None:
        """Load quantized GGUF model into memory (stub for Task 1)."""
        self.is_loaded = False

    def generate(
        self,
        question: str,
        chunks: Sequence[RetrievedChunk],
        ocr_text: str | None = None,
        active_context: str | None = None,
    ) -> str:
        """Generate a concise technical answer grounded in retrieved chunks."""
        return "LLM engine scaffold ready (not yet loaded)."