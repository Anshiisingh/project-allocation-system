"""Assign each team to a faculty supervisor.

Similarity is semantic: a team's text is compared with a supervisor's whole expertise profile.
Each expertise area is also compared on its own, but only to say which area matched best. (Mixing
the per-area similarity into the score was tried and did not improve the evaluation.)

The assignment is solved for all teams at once (Hungarian algorithm). Giving every team its own
favourite in turn is not good enough: early teams use up supervisors that later teams need more.
"""

import re
from collections.abc import Collection, Sequence
from dataclasses import dataclass

import numpy as np
from scipy.optimize import linear_sum_assignment

from .embeddings import Embedder

FORBIDDEN = 1e6


class Infeasible(ValueError):
    """The capacities and exclusions leave no way to give every team a supervisor."""


@dataclass(frozen=True)
class Similarity:
    scores: np.ndarray  # teams x faculty
    best_area: list[list[str]]


def split_areas(expertise: str) -> list[str]:
    areas = [a.strip(" .") for a in re.split(r"[,;\n]", expertise)]
    return [a for a in areas if a] or [expertise]


def similarity(embedder: Embedder, teams: Sequence[str], faculty: Sequence[str]) -> Similarity:
    team_vectors = embedder.embed(teams)
    scores = team_vectors @ embedder.embed(faculty).T
    best_area: list[list[str]] = [[] for _ in teams]
    for areas in map(split_areas, faculty):
        for t, top in enumerate((team_vectors @ embedder.embed(areas).T).argmax(axis=1)):
            best_area[t].append(areas[top])
    return Similarity(scores=scores, best_area=best_area)


def assign(
    scores: np.ndarray,
    capacities: Sequence[int],
    excluded: Collection[tuple[int, int]] = (),
    load_penalty: float = 0.02,
) -> list[int]:
    """Return the faculty index for each team, maximising total score within capacity.

    A supervisor's second, third, ... team costs a little more each time, so work spreads out
    when scores are close. The rising cost keeps the problem exactly solvable: the solver always
    fills a supervisor's cheaper seats first.
    """
    teams = scores.shape[0]
    if teams == 0:
        return []
    if sum(capacities) < teams:
        raise Infeasible(f"{teams} teams need a supervisor but only {sum(capacities)} places exist")

    # No supervisor can take more than every team, so larger capacities add nothing.
    seats = [(f, n) for f, c in enumerate(capacities) for n in range(min(c, teams))]
    gain = scores.astype(float).copy()
    for team, member in excluded:
        gain[team, member] = -FORBIDDEN
    cost = np.array([[load_penalty * n - gain[t, f] for f, n in seats] for t in range(teams)])
    rows, columns = linear_sum_assignment(cost)
    if len(rows) < teams or cost[rows, columns].max() > FORBIDDEN / 2:
        raise Infeasible("Every remaining supervisor is full or excluded for at least one team")
    chosen = dict(zip(rows.tolist(), columns.tolist(), strict=True))
    return [seats[chosen[t]][0] for t in range(teams)]
