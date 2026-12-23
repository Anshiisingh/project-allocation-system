import pytest

from nlp_service import summarize
from nlp_service.summarize import (
    abstractive_summary,
    check,
    chunk,
    extractive_summary,
    split_sentences,
)

REPORT = """Introduction

The team built a soil sensor network for small farms. The soil sensor network reports moisture
every 15 minutes. Farmers read moisture values from the soil sensor network on a phone.

The weather was pleasant during the visit to the site. Dr. Rao reviewed the design, e.g. the
battery box, in March."""


class FakeWriter:
    name = "fake"

    def __init__(self):
        self.calls = []

    def count_tokens(self, text):
        return len(text.split())

    def summarize(self, text):
        self.calls.append(text)
        return " ".join(text.split()[:5]) + "."


def test_sentences_survive_abbreviations_and_line_breaks():
    sentences = split_sentences(REPORT)
    assert sentences[0] == "Introduction"
    assert sentences[-1] == "Dr. Rao reviewed the design, e.g. the battery box, in March."
    assert len(sentences) == 6


def test_extractive_uses_only_report_sentences_in_order(words):
    summary = split_sentences(extractive_summary(words, REPORT, 2))
    source = split_sentences(REPORT)
    positions = [source.index(s) for s in summary]
    assert len(positions) == 2 and positions == sorted(positions)
    assert "Introduction" not in summary


def test_extractive_handles_short_text(words):
    assert extractive_summary(words, "Too short", 4) == "Too short"


def test_chunks_keep_every_word_within_the_limit():
    text = [" ".join(f"w{i}" for i in range(50)), "a b c.", "d e f."]
    parts = chunk(text, lambda t: len(t.split()), 10)
    assert all(len(p.split()) <= 10 for p in parts)
    assert " ".join(parts).split() == " ".join(text).split()


def test_long_reports_are_summarised_in_parts(monkeypatch):
    monkeypatch.setattr(summarize, "CHUNK_TOKENS", 20)
    writer = FakeWriter()
    abstractive_summary(writer, "One two three four five six seven eight nine ten. " * 4)
    assert len(writer.calls) == 3  # two parts, then one pass over their summaries


def test_check_flags_numbers_the_report_never_mentions(words):
    result = check(words, "It reports every 15 minutes. Accuracy was 97.5 percent.", REPORT)
    assert [s.unsupported_numbers for s in result] == [[], ["97.5"]]
    assert "15 minutes" in result[0].source


@pytest.mark.abstractive
def test_distilbart_writes_a_checked_summary(minilm):
    pytest.importorskip("transformers")
    from nlp_service.config import Settings

    writer = summarize.DistilBart(Settings().summary_model, Settings().summary_revision)
    summary = abstractive_summary(writer, REPORT)
    assert 5 < len(summary.split()) < 120
    assert max(s.support for s in check(minilm, summary, REPORT)) > 0.6
