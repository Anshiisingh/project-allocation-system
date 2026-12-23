import numpy as np
import pytest

pytestmark = pytest.mark.model


def test_meaning_beats_shared_words(minilm):
    query, paraphrase, lookalike = minilm.embed(
        [
            "detecting tumours in MRI scans",
            "finding cancer in medical images",
            "detecting potholes in road scans",
        ]
    )
    assert query @ paraphrase > query @ lookalike


def test_padding_and_cache_do_not_change_a_vector(minilm):
    alone = minilm.embed(["robotics"])[0]
    minilm._cache.clear()
    batched = minilm.embed(["robotics", "a much longer sentence about something else " * 5])[0]
    assert np.allclose(alone, batched, atol=1e-5)
    assert np.isclose(np.linalg.norm(alone), 1.0)
