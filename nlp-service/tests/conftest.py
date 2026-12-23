import hashlib
import re

import numpy as np
import pytest

from nlp_service.config import Settings
from nlp_service.embeddings import MiniLmEmbedder


class WordEmbedder:
    """Deterministic stand-in: texts that share words are similar. No download needed."""

    name = "word-hash"

    def embed(self, texts):
        rows = np.zeros((len(texts), 256), dtype=np.float32)
        for row, text in zip(rows, texts, strict=True):
            for word in re.findall(r"\w+", text.lower()):
                row[int(hashlib.md5(word.encode()).hexdigest(), 16) % 256] += 1
        return rows / np.maximum(np.linalg.norm(rows, axis=1, keepdims=True), 1e-12)


@pytest.fixture
def words():
    return WordEmbedder()


@pytest.fixture(scope="session")
def minilm():
    return MiniLmEmbedder(Settings().model_dir)
