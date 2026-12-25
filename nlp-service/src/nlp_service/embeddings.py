"""Sentence embeddings with all-MiniLM-L6-v2, run through ONNX Runtime.

The ONNX build is the one published by the Chroma project. It is checked against a pinned
SHA-256 before use, so a changed or truncated download fails loudly instead of silently
producing different matches.
"""

import hashlib
import os
import tarfile
import tempfile
from collections import OrderedDict
from collections.abc import Sequence
from pathlib import Path
from threading import Lock
from typing import Protocol

import httpx
import numpy as np

MODEL_NAME = "all-MiniLM-L6-v2"
MODEL_URL = "https://chroma-onnx-models.s3.amazonaws.com/all-MiniLM-L6-v2/onnx.tar.gz"
MODEL_SHA256 = "913d7300ceae3b2dbc2c50d1de4baacab4be7b9380491c27fab7418616a16ec3"
MAX_TOKENS = 256
BATCH_SIZE = 32
CACHE_SIZE = 4096


class Embedder(Protocol):
    name: str

    def embed(self, texts: Sequence[str]) -> np.ndarray:
        """Return one L2-normalised row per text, so a dot product is a cosine similarity."""
        ...


def download_model(model_dir: Path) -> Path:
    """Fetch and verify the model once. Returns the folder that holds model.onnx."""
    target = model_dir / MODEL_NAME
    if (target / "onnx" / "model.onnx").exists():
        return target / "onnx"

    model_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=model_dir) as tmp:
        archive = Path(tmp) / "onnx.tar.gz"
        digest = hashlib.sha256()
        with (
            httpx.stream("GET", MODEL_URL, timeout=120, follow_redirects=True) as response,
            archive.open("wb") as out,
        ):
            response.raise_for_status()
            for chunk in response.iter_bytes():
                digest.update(chunk)
                out.write(chunk)
        if digest.hexdigest() != MODEL_SHA256:
            raise RuntimeError(f"Checksum mismatch for {MODEL_URL}: got {digest.hexdigest()}")

        unpacked = Path(tmp) / "unpacked"
        with tarfile.open(archive) as tar:
            tar.extractall(unpacked, filter="data")
        # The rename is atomic, so a second process never sees a half-unpacked model.
        try:
            os.rename(unpacked, target)
        except OSError:
            if not (target / "onnx" / "model.onnx").exists():
                raise
    return target / "onnx"


class MiniLmEmbedder:
    name = MODEL_NAME

    def __init__(self, model_dir: Path):
        import onnxruntime
        from tokenizers import Tokenizer

        folder = download_model(model_dir)
        self._tokenizer = Tokenizer.from_file(str(folder / "tokenizer.json"))
        self._tokenizer.enable_truncation(max_length=MAX_TOKENS)
        self._tokenizer.enable_padding()
        # Recent versions report usage to Microsoft by default. A student system should not.
        onnxruntime.disable_telemetry_events()
        self._session = onnxruntime.InferenceSession(
            str(folder / "model.onnx"), providers=["CPUExecutionProvider"]
        )
        self._cache: OrderedDict[str, np.ndarray] = OrderedDict()
        self._lock = Lock()

    def embed(self, texts: Sequence[str]) -> np.ndarray:
        if not texts:
            return np.zeros((0, 384), dtype=np.float32)
        with self._lock:
            found = {t: self._cache[t] for t in texts if t in self._cache}
        missing = [t for t in dict.fromkeys(texts) if t not in found]
        for start in range(0, len(missing), BATCH_SIZE):
            batch = missing[start : start + BATCH_SIZE]
            found.update(zip(batch, self._encode(batch), strict=True))
        with self._lock:
            for text in missing:
                self._cache[text] = found[text]
            while len(self._cache) > CACHE_SIZE:
                self._cache.popitem(last=False)
        return np.stack([found[t] for t in texts])

    def _encode(self, batch: list[str]) -> np.ndarray:
        encoded = self._tokenizer.encode_batch(batch)
        ids = np.array([e.ids for e in encoded], dtype=np.int64)
        mask = np.array([e.attention_mask for e in encoded], dtype=np.int64)
        hidden = self._session.run(
            None,
            {"input_ids": ids, "attention_mask": mask, "token_type_ids": np.zeros_like(ids)},
        )[0]
        # Mean pooling over real tokens only: padding must not change an embedding.
        weights = mask[..., None].astype(np.float32)
        pooled = (hidden * weights).sum(axis=1) / np.maximum(weights.sum(axis=1), 1e-9)
        return pooled / np.maximum(np.linalg.norm(pooled, axis=1, keepdims=True), 1e-12)
