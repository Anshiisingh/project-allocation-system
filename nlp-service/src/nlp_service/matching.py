"""Assign each team to a faculty supervisor.

Similarity is semantic: a team's text is compared with a supervisor's whole expertise profile.
Each expertise area is also compared on its own, but only to say which area matched best. (Mixing
the per-area similarity into the score was tried and did not improve the evaluation.)

The assignment is solved for all teams at once (Hungarian algorithm). Giving every team its own
favourite in turn is not good enough: early teams use up supervisors that later teams need more.

Because the solver is exact and fast, the same function also answers questions about a result: what
if this team got that supervisor, and where would one more place help?
"""

import re
from collections.abc import Collection, Mapping, Sequence
from dataclasses import dataclass

import numpy as np
from scipy.optimize import LinearConstraint, linear_sum_assignment, milp

from .embeddings import Embedder

FORBIDDEN = 1e6
# Below this, a match in the demo data was usually off topic.
WEAK = 0.25
STAY = 0.02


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
    protect_weak: bool = False,
    pinned: Mapping[int, int] | None = None,
    current: Mapping[int, int] | None = None,
) -> list[int]:
    """Return the faculty index for each team, maximising total score within capacity.

    A supervisor's second, third, ... team costs a little more each time, so work spreads out
    when scores are close. The rising cost keeps the problem exactly solvable: the solver always
    fills a supervisor's cheaper seats first.

    `protect_weak` makes a weak match count for less than it scores (see `_worth`). `pinned` teams
    get the given supervisor whatever the score. Teams in `current` keep their supervisor unless
    moving is worth more than STAY, so that a small change does not reshuffle everyone.
    """
    teams = scores.shape[0]
    if sum(capacities) < teams:
        raise Infeasible(f"{teams} teams need a supervisor but only {sum(capacities)} places exist")
    worth = _worth(scores, protect_weak)
    for team, member in (current or {}).items():
        worth[team, member] += STAY
    allowed = _allowed(scores.shape, excluded, pinned or {})
    chosen = _solve(worth, capacities, allowed, load_penalty)
    if None in chosen:
        raise Infeasible("Every remaining supervisor is full or excluded for at least one team")
    return chosen


def _worth(scores: np.ndarray, protect_weak: bool) -> np.ndarray:
    """Below WEAK, each missing point costs three more, so good matches give way to bad ones."""
    worth = scores.astype(float)
    return worth - 3 * np.maximum(0, WEAK - worth) if protect_weak else worth


def _allowed(
    shape: tuple[int, int], excluded: Collection[tuple[int, int]], pinned: Mapping[int, int]
) -> np.ndarray:
    allowed = np.ones(shape, dtype=bool)
    for team, member in pinned.items():
        allowed[team] = False
        allowed[team, member] = True
    for team, member in excluded:
        allowed[team, member] = False
    return allowed


def _solve(
    worth: np.ndarray, capacities: Sequence[int], allowed: np.ndarray, load_penalty: float
) -> list[int | None]:
    """The best assignment that places as many teams as possible. None means no place was left."""
    teams = worth.shape[0]
    # No supervisor can take more than every team, so larger capacities add nothing.
    seats = [(f, n) for f, c in enumerate(capacities) for n in range(min(c, teams))]
    member = np.array([f for f, _ in seats], dtype=int)
    turn = np.array([n for _, n in seats], dtype=float)
    cost = np.where(allowed[:, member], load_penalty * turn - worth[:, member], FORBIDDEN)
    # One spare seat per team, dearer than any real one and cheaper than a forbidden one.
    cost = np.hstack([cost, np.full((teams, teams), FORBIDDEN / 1000)])
    _, columns = linear_sum_assignment(cost)
    return [seats[c][0] if c < len(seats) else None for c in columns.tolist()]


@dataclass(frozen=True)
class Bottleneck:
    member: int
    placed: int  # teams that would get a supervisor and have none now
    gain: float  # rise in similarity, summed over the teams that have one either way
    changes: list[tuple[int, int | None, int]]  # team, supervisor now, supervisor then


def bottlenecks(
    scores: np.ndarray,
    capacities: Sequence[int],
    excluded: Collection[tuple[int, int]] = (),
    load_penalty: float = 0.02,
    protect_weak: bool = False,
) -> tuple[int, list[Bottleneck]]:
    """Teams without a place, and what one more place with each supervisor would change.

    Solved again for each supervisor, so chains count: a new place may help a team that never
    meets that supervisor, because someone else moves over and frees a better match.
    """
    allowed = _allowed(scores.shape, excluded, {})
    worth = _worth(scores, protect_weak)
    now = _solve(worth, capacities, allowed, load_penalty)
    found = []
    for member, capacity in enumerate(capacities):
        if now.count(member) < capacity:
            continue  # there is room already, and nobody wants it
        more = [*capacities[:member], capacity + 1, *capacities[member + 1 :]]
        then = _solve(worth, more, allowed, load_penalty)
        changes = [(t, a, b) for t, (a, b) in enumerate(zip(now, then, strict=True)) if a != b]
        gain = sum(float(scores[t, b] - scores[t, a]) for t, a, b in changes if a is not None)
        placed = sum(a is None for _, a, _ in changes)
        if placed or gain > 0.005:
            found.append(Bottleneck(member, placed, gain, changes))
    found.sort(key=lambda b: (-b.placed, -b.gain))
    return now.count(None), found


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
