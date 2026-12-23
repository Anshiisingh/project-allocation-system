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
from scipy.optimize import LinearConstraint, linear_sum_assignment, milp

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


def assign_panels(
    scores: np.ndarray,
    size: int,
    max_load: int,
    excluded: Collection[tuple[int, int]] = (),
    load_penalty: float = 0.05,
) -> list[list[int]]:
    """Give every team `size` different evaluators, none of whom evaluates more than `max_load`.

    The Hungarian algorithm would let one person fill two seats of the same panel, so this is
    written as an integer program instead. Each evaluator's n-th panel costs `load_penalty * n`
    extra, which spreads the work. Evaluators are listed with the best fit first.
    """
    teams, faculty = scores.shape
    pairs = teams * faculty
    # Variables: one per team and evaluator, then one per evaluator and seat.
    cost = np.concatenate([-scores.ravel(), np.tile(load_penalty * np.arange(max_load), faculty)])
    per_team = np.zeros((teams, cost.size))
    per_evaluator = np.zeros((faculty, cost.size))
    for t in range(teams):
        per_team[t, t * faculty : (t + 1) * faculty] = 1
    for f in range(faculty):
        per_evaluator[f, f:pairs:faculty] = 1  # panels given to f ...
        per_evaluator[f, pairs + f * max_load : pairs + (f + 1) * max_load] = -1  # ... = seats used
    upper = np.ones(cost.size)
    for team, member in excluded:
        upper[team * faculty + member] = 0
    result = milp(
        cost,
        integrality=np.ones(cost.size),
        bounds=(0, upper),
        constraints=[
            LinearConstraint(per_team, size, size),
            LinearConstraint(per_evaluator, 0, 0),
        ],
    )
    if result.x is None:
        raise Infeasible(f"Not enough evaluators for {teams} panels of {size}")
    chosen = result.x[:pairs].reshape(teams, faculty) > 0.5
    return [
        sorted(np.flatnonzero(row).tolist(), key=lambda f: -s[f])
        for row, s in zip(chosen, scores, strict=True)
    ]
