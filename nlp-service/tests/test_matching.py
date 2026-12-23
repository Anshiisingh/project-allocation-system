from itertools import combinations, product

import numpy as np
import pytest
from hypothesis import given, settings
from hypothesis import strategies as st

from nlp_service.matching import Infeasible, assign, assign_panels, similarity, split_areas


def objective(choice, scores, penalty):
    total, load = 0.0, {}
    for team, member in enumerate(choice):
        total += scores[team, member] - penalty * load.get(member, 0)
        load[member] = load.get(member, 0) + 1
    return total


@settings(max_examples=80, deadline=None)
@given(st.integers(1, 5), st.integers(1, 4), st.integers(0, 10_000), st.floats(0, 0.3))
def test_matches_brute_force_optimum(teams, faculty, seed, penalty):
    rng = np.random.default_rng(seed)
    scores = rng.random((teams, faculty))
    capacities = rng.integers(0, 4, faculty).tolist()
    feasible = [
        c
        for c in product(range(faculty), repeat=teams)
        if all(c.count(f) <= capacities[f] for f in range(faculty))
    ]
    if not feasible:
        with pytest.raises(Infeasible):
            assign(scores, capacities, load_penalty=penalty)
        return
    chosen = tuple(assign(scores, capacities, load_penalty=penalty))
    assert chosen in feasible
    best = max(objective(c, scores, penalty) for c in feasible)
    assert objective(chosen, scores, penalty) == pytest.approx(best)


def test_looks_past_the_first_teams_favourite():
    # In turn: team 0 takes faculty 0 and team 1 is left with a 0.0 match.
    assert assign(np.array([[0.9, 0.8], [0.9, 0.0]]), [1, 1]) == [1, 0]


def test_exclusions_are_respected_or_reported():
    scores = np.array([[0.9, 0.1]])
    assert assign(scores, [1, 1], {(0, 0)}) == [1]
    with pytest.raises(Infeasible):
        assign(scores, [1, 1], {(0, 0), (0, 1)})


def test_load_spreads_when_scores_are_close():
    scores = np.array([[0.50, 0.49], [0.50, 0.49]])
    assert sorted(assign(scores, [2, 2], load_penalty=0.02)) == [0, 1]
    assert assign(scores, [2, 2], load_penalty=0.0) == [0, 0]


def test_similarity_reports_the_matching_area(words):
    result = similarity(words, ["soil sensors for farms"], ["compilers, soil sensors", "banking"])
    assert result.best_area == [["soil sensors", "banking"]]
    assert result.scores[0, 0] > result.scores[0, 1]


def test_split_areas():
    assert split_areas("NLP, speech; vision.\nrobotics") == ["NLP", "speech", "vision", "robotics"]
    assert split_areas(",") == [","]


@settings(max_examples=60, deadline=None)
@given(
    st.integers(1, 3), st.integers(1, 4), st.integers(1, 3), st.integers(1, 3), st.integers(0, 9999)
)
def test_panels_match_brute_force_optimum(teams, faculty, size, max_load, seed):
    rng = np.random.default_rng(seed)
    scores = rng.random((teams, faculty))
    excluded = {(t, int(rng.integers(faculty))) for t in range(teams)}
    options = [
        [p for p in combinations(range(faculty), size) if all((t, f) not in excluded for f in p)]
        for t in range(teams)
    ]

    def value(panels):
        load = np.bincount([f for p in panels for f in p], minlength=faculty)
        if load.max() > max_load:
            return None
        gain = sum(scores[t, f] for t, p in enumerate(panels) for f in p)
        return gain - 0.05 * sum(n * (n - 1) / 2 for n in load)

    values = [v for panels in product(*options) if (v := value(panels)) is not None]
    if not values:
        with pytest.raises(Infeasible):
            assign_panels(scores, size, max_load, excluded)
        return
    chosen = assign_panels(scores, size, max_load, excluded)
    assert all(tuple(sorted(p)) in options[t] for t, p in enumerate(chosen))
    assert value(chosen) == pytest.approx(max(values), abs=1e-3)
