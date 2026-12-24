from __future__ import annotations

import logging
import os
from pathlib import Path
from typing import Any, Literal, Protocol, Sequence

from rag_engine import RetrievedChunk

logger = logging.getLogger(__name__)

RouteType = Literal["EDGE_RAG", "EDGE_SERIAL", "CLOUD_ESCALATION"]

SYSTEM_PROMPT = (
    "Sei BenchMate, un assistente tecnico da banco per elettronica e riparazioni. "
    "Rispondi nella stessa lingua della domanda in modo sintetico, chiaro e preciso "
    "(massimo 3-4 frasi, adatte alla lettura vocale), basandoti SOLO sui passaggi "
    "dei manuali forniti. Cita il manuale e la pagina quando utile. "
    "Se i passaggi non contengono l'informazione richiesta, dillo chiaramente."
)


class ChatBackendProtocol(Protocol):
    """Minimal interface compatible with llama_cpp.Llama.create_chat_completion."""

    def create_chat_completion(
        self,
        messages: list[dict[str, str]],
        max_tokens: int = 256,
        temperature: float = 0.2,
    ) -> dict[str, Any]: ...


def decide_route(confidence: float, tau: float, has_chunks: bool) -> RouteType:
    """Route locally when RAG confidence meets threshold tau, else escalate to Cloud."""
    if has_chunks and confidence >= tau:
        return "EDGE_RAG"
    return "CLOUD_ESCALATION"


def build_rag_query(
    question: str,
    ocr_text: str | None = None,
    active_context: str | None = None,
) -> str:
    """Combine user question with optional OCR text and active device context."""
    parts = [question.strip()]
    if active_context and active_context.strip():
        parts.append(f"Dispositivo: {active_context.strip()}")
    if ocr_text and ocr_text.strip():
        parts.append(f"Serigrafia OCR: {ocr_text.strip()}")
    return " | ".join(parts)


def build_messages(
    question: str,
    chunks: Sequence[RetrievedChunk],
    ocr_text: str | None = None,
    active_context: str | None = None,
) -> list[dict[str, str]]:
    """Build chat messages grounded in the retrieved manual chunks."""
    context_lines: list[str] = []
    for idx, chunk in enumerate(chunks, start=1):
        snippet = chunk.text[:600].strip()
        context_lines.append(f"[{idx}] ({chunk.pdf}, p.{chunk.page}): {snippet}")

    user_parts = [f"Domanda: {question.strip()}"]
    if active_context and active_context.strip():
        user_parts.append(f"Contesto attivo: {active_context.strip()}")
    if ocr_text and ocr_text.strip():
        user_parts.append(f"Testo OCR rilevato: {ocr_text.strip()}")
    user_parts.append("Estratti dai manuali:\n" + "\n".join(context_lines))

    return [
        {"role": "system", "content": SYSTEM_PROMPT},
        {"role": "user", "content": "\n\n".join(user_parts)},
    ]


class LlmEngine:
    """CPU-only local GGUF LLM wrapper via llama-cpp-python."""

    def __init__(
        self,
        model_path: str | Path | None = None,
        n_ctx: int | None = None,
        n_threads: int | None = None,
        max_tokens: int | None = None,
        backend: ChatBackendProtocol | None = None,
    ) -> None:
        default_path = os.getenv(
            "LLM_MODEL_PATH", "models/qwen2.5-1.5b-instruct-q4_k_m.gguf"
        )
        self.model_path = Path(model_path or default_path)
        self.n_ctx = n_ctx or int(os.getenv("LLM_N_CTX", "2048"))
        self.n_threads = n_threads or int(os.getenv("LLM_N_THREADS", "4"))
        self.max_tokens = max_tokens or int(os.getenv("LLM_MAX_TOKENS", "220"))
        self._backend: ChatBackendProtocol | None = backend
        self.is_loaded: bool = backend is not None

    def load(self) -> None:
        """Load the quantized GGUF model into memory if available."""
        if self._backend is not None:
            self.is_loaded = True
            return

        if not self.model_path.exists():
            logger.warning(
                "GGUF model not found at '%s'. Running in extractive fallback mode.",
                self.model_path,
            )
            self.is_loaded = False
            return

        try:
            from llama_cpp import Llama

            self._backend = Llama(
                model_path=str(self.model_path),
                n_ctx=self.n_ctx,
                n_threads=self.n_threads,
                verbose=False,
            )
            self.is_loaded = True
            logger.info("Loaded local GGUF model: %s", self.model_path.name)
        except Exception as exc:
            logger.warning(
                "Could not initialize llama-cpp-python (%s). Using extractive fallback.",
                exc,
            )
            self._backend = None
            self.is_loaded = False

    def generate(
        self,
        question: str,
        chunks: Sequence[RetrievedChunk],
        ocr_text: str | None = None,
        active_context: str | None = None,
    ) -> str:
        """Generate a concise technical answer grounded in retrieved chunks."""
        if not chunks:
            return "Nessun estratto rilevante trovato nei manuali locali."

        if self._backend is None:
            top = chunks[0]
            return (
                f"[Fallback estrattivo — {top.pdf}, p.{top.page}] "
                f"{top.text[:350].strip()}"
            )

        messages = build_messages(
            question=question,
            chunks=chunks,
            ocr_text=ocr_text,
            active_context=active_context,
        )
        response = self._backend.create_chat_completion(
            messages=messages,
            max_tokens=self.max_tokens,
            temperature=0.2,
        )
        content = response["choices"][0]["message"]["content"]
        return str(content).strip()