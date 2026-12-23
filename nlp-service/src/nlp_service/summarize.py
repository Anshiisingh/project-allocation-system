"""Summarise student reports, and check each summary against the report it came from.

Two methods, both transformer based:

* abstractive: DistilBART writes new sentences. Long reports are summarised in parts.
* extractive: MiniLM picks the report's own most central, least repetitive sentences.

A model that writes new sentences can state things the report never said. So every summary
sentence is returned with its closest source sentence, the similarity between them, and any
number that does not occur in the report. These are warnings for the reader, not proof.
"""

import re
from collections.abc import Callable
from dataclasses import dataclass
from threading import Lock
from typing import Protocol

import numpy as np

from .embeddings import Embedder

NUMBER = re.compile(r"\d+(?:[.,]\d+)*")
BOUNDARY = re.compile(r"(?<=[.!?])[\"')\]]*\s+(?=[\"'(\[]?[A-Z0-9])")
ABBREVIATION = re.compile(r"(?:\b(?:e\.g|i\.e|etc|vs|Dr|Mr|Ms|Mrs|Prof|Fig|Eq|No|al|approx))\.$")
CHUNK_TOKENS = 900
REDUNDANCY = 0.35


@dataclass(frozen=True)
class CheckedSentence:
    text: str
    source: str
    support: float
    unsupported_numbers: list[str]


class AbstractiveModel(Protocol):
    name: str

    def count_tokens(self, text: str) -> int: ...

    def summarize(self, text: str) -> str: ...


class AbstractiveUnavailable(RuntimeError):
    """PyTorch/Transformers are not installed or the model could not be loaded."""


def split_sentences(text: str) -> list[str]:
    sentences: list[str] = []
    for block in re.split(r"\n\s*\n", text):
        parts: list[str] = []
        for piece in BOUNDARY.split(" ".join(block.split())):
            if parts and ABBREVIATION.search(parts[-1]):
                parts[-1] += " " + piece
            elif piece:
                parts.append(piece)
        sentences.extend(parts)
    return sentences


def extractive_summary(embedder: Embedder, text: str, count: int) -> str:
    sentences = split_sentences(text)
    # Headings and fragments are poor summary sentences, unless they are all there is.
    candidates = [s for s in sentences if len(s.split()) >= 6 and s[-1] in ".!?"] or sentences
    if len(candidates) <= count:
        return " ".join(candidates)
    vectors = embedder.embed(candidates)
    centrality = vectors @ vectors.mean(axis=0)
    chosen: list[int] = []
    while len(chosen) < count:
        value = centrality.copy()
        if chosen:
            value -= REDUNDANCY * (vectors @ vectors[chosen].T).max(axis=1)
            value[chosen] = -np.inf
        chosen.append(int(value.argmax()))
    return " ".join(candidates[i] for i in sorted(chosen))


def chunk(sentences: list[str], count_tokens: Callable[[str], int], limit: int) -> list[str]:
    """Pack whole sentences into chunks. A single oversized sentence is split on words."""
    pieces: list[str] = []
    for sentence in sentences:
        if count_tokens(sentence) <= limit:
            pieces.append(sentence)
            continue
        words = sentence.split()
        step = max(1, limit * len(words) // (count_tokens(sentence) + 1) // 2)
        pieces.extend(" ".join(words[i : i + step]) for i in range(0, len(words), step))
    chunks: list[str] = []
    current: list[str] = []
    used = 0
    for piece in pieces:
        size = count_tokens(piece)
        if current and used + size > limit:
            chunks.append(" ".join(current))
            current, used = [], 0
        current.append(piece)
        used += size
    if current:
        chunks.append(" ".join(current))
    return chunks


def abstractive_summary(model: AbstractiveModel, text: str) -> str:
    chunks = chunk(split_sentences(text), model.count_tokens, CHUNK_TOKENS)
    summaries = [model.summarize(c) for c in chunks]
    joined = " ".join(summaries)
    # One more pass over the part summaries, if they still fit in the model's window.
    if len(chunks) > 1 and model.count_tokens(joined) <= CHUNK_TOKENS:
        return model.summarize(joined)
    return joined


def check(embedder: Embedder, summary: str, text: str) -> list[CheckedSentence]:
    sentences = split_sentences(summary)
    source = split_sentences(text)
    if not sentences or not source:
        return []
    scores = embedder.embed(sentences) @ embedder.embed(source).T
    known = set(NUMBER.findall(text))
    return [
        CheckedSentence(
            text=sentence,
            source=source[int(row.argmax())],
            support=float(row.max()),
            unsupported_numbers=[n for n in NUMBER.findall(sentence) if n not in known],
        )
        for sentence, row in zip(sentences, scores, strict=True)
    ]


class DistilBart:
    """Loaded on first use, because most requests never need it."""

    def __init__(self, name: str, revision: str):
        self.name = name
        self._revision = revision
        self._lock = Lock()
        self._loaded = None

    def _load(self):
        with self._lock:
            if self._loaded is None:
                try:
                    import torch
                    from transformers import AutoModelForSeq2SeqLM, AutoTokenizer

                    tokenizer = AutoTokenizer.from_pretrained(self.name, revision=self._revision)
                    model = AutoModelForSeq2SeqLM.from_pretrained(
                        self.name,
                        revision=self._revision,
                        use_safetensors=True,
                        dtype=torch.float32,  # stored as float16, which is slow on a CPU
                    )
                except (ImportError, OSError) as error:
                    raise AbstractiveUnavailable(str(error)) from error
                self._loaded = (tokenizer, model.eval())
        return self._loaded

    def count_tokens(self, text: str) -> int:
        tokenizer, _ = self._load()
        return len(tokenizer(text, add_special_tokens=False)["input_ids"])

    def summarize(self, text: str) -> str:
        import torch

        tokenizer, model = self._load()
        inputs = tokenizer(text, return_tensors="pt", truncation=True, max_length=1024)
        length = inputs["input_ids"].shape[1]
        with torch.inference_mode():
            output = model.generate(
                input_ids=inputs["input_ids"],
                attention_mask=inputs["attention_mask"],
                num_beams=4,
                do_sample=False,
                max_length=min(142, max(24, length)),
                min_length=min(40, length // 3),
                no_repeat_ngram_size=3,
            )
        text = tokenizer.decode(output[0], skip_special_tokens=True).strip()
        return re.sub(r"\s+([.,;:!?])", r"\1", text)  # its training data had "word ." spacing
