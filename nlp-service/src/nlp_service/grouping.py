"""Group students into equal-sized teams with shared interests and varied skills.

Plain k-means cannot be used directly because it produces clusters of any size. Here:

1. Balanced k-means: the assignment step is solved as a min-cost assignment problem where each
   team has a fixed number of seats, so every iteration keeps the sizes exact.
2. Swap refinement: two students trade places whenever that raises the objective

       sum over teams of  cohesion + skill_weight * skill_diversity

   where cohesion is the mean pairwise cosine similarity of interests and skill diversity is the
   number of distinct skills divided by the number of skills listed. Swaps keep sizes exact too.
"""

from collections.abc import Sequence
from dataclasses import dataclass
from itertools import combinations

import numpy as np
from scipy.optimize import linear_sum_assignment
from sklearn.feature_extraction.text import CountVectorizer

from .embeddings import Embedder

RESTARTS = 8
MAX_ITERATIONS = 50
MAX_SWAP_PASSES = 10
EPSILON = 1e-9


@dataclass(frozen=True)
class Team:
    members: list[int]
    cohesion: float
    skill_diversity: float


def team_sizes(students: int, team_size: int) -> list[int]:
    """Fewest teams that respect the maximum size, with sizes differing by at most one."""
    if students < 1 or team_size < 1:
        raise ValueError("students and team_size must be positive")
    teams = -(-students // team_size)
    base, extra = divmod(students, teams)
    return [base + 1] * extra + [base] * (teams - extra)


def cohesion(members: Sequence[int], similarity: np.ndarray) -> float:
    if len(members) < 2:
        return 1.0
    block = similarity[np.ix_(members, members)]
    n = len(members)
    return float((block.sum() - np.trace(block)) / (n * (n - 1)))


def skill_diversity(members: Sequence[int], skills: Sequence[frozenset[str]]) -> float:
    listed = sum(len(skills[m]) for m in members)
    if listed == 0:
        return 0.0
    return len(frozenset().union(*(skills[m] for m in members))) / listed


def form_teams(
    vectors: np.ndarray,
    skills: Sequence[Sequence[str]],
    team_size: int,
    skill_weight: float,
    seed: int = 0,
) -> list[Team]:
    sizes = team_sizes(len(vectors), team_size)
    skill_sets = [frozenset(s.strip().lower() for s in row if s.strip()) for row in skills]
    similarity = vectors @ vectors.T
    rng = np.random.default_rng(seed)

    def score(members: Sequence[int]) -> float:
        value = cohesion(members, similarity)
        return value + skill_weight * skill_diversity(members, skill_sets)

    def total(teams: list[list[int]]) -> float:
        return sum(score(t) for t in teams)

    starts = (_balanced_kmeans(vectors, sizes, rng) for _ in range(RESTARTS))
    best = _refine(max(starts, key=total), score)
    return [
        Team(
            members=sorted(team),
            cohesion=cohesion(team, similarity),
            skill_diversity=skill_diversity(team, skill_sets),
        )
        for team in best
    ]


def _balanced_kmeans(
    vectors: np.ndarray, sizes: list[int], rng: np.random.Generator
) -> list[list[int]]:
    seats = np.repeat(np.arange(len(sizes)), sizes)
    centroids = _spread_out_seeds(vectors, len(sizes), rng)
    labels = None
    for _ in range(MAX_ITERATIONS):
        _, chosen = linear_sum_assignment(-(vectors @ centroids[seats].T))
        updated = seats[chosen]
        if labels is not None and np.array_equal(updated, labels):
            break
        labels = updated
        centroids = np.stack([vectors[labels == t].mean(axis=0) for t in range(len(sizes))])
        centroids /= np.maximum(np.linalg.norm(centroids, axis=1, keepdims=True), 1e-12)
    return [np.flatnonzero(labels == t).tolist() for t in range(len(sizes))]


def _spread_out_seeds(vectors: np.ndarray, count: int, rng: np.random.Generator) -> np.ndarray:
    """k-means++ seeding: prefer starting points far from those already chosen."""
    chosen = [int(rng.integers(len(vectors)))]
    while len(chosen) < count:
        distance = np.clip(1 - (vectors @ vectors[chosen].T).max(axis=1), 0, None)
        distance[chosen] = 0
        if distance.sum() <= EPSILON:  # everyone left is a duplicate of a chosen seed
            rest = np.setdiff1d(np.arange(len(vectors)), chosen)
            chosen.append(int(rng.choice(rest)))
        else:
            chosen.append(int(rng.choice(len(vectors), p=distance / distance.sum())))
    return vectors[chosen].copy()


def _refine(teams: list[list[int]], score) -> list[list[int]]:
    scores = [score(t) for t in teams]
    for _ in range(MAX_SWAP_PASSES):
        improved = False
        for a, b in combinations(range(len(teams)), 2):
            for i in range(len(teams[a])):
                for j in range(len(teams[b])):
                    new_a, new_b = teams[a].copy(), teams[b].copy()
                    new_a[i], new_b[j] = teams[b][j], teams[a][i]
                    score_a, score_b = score(new_a), score(new_b)
                    if score_a + score_b > scores[a] + scores[b] + EPSILON:
                        teams[a], teams[b] = new_a, new_b
                        scores[a], scores[b] = score_a, score_b
                        improved = True
        if not improved:
            break
    return teams


def keywords(embedder: Embedder, texts: Sequence[str], count: int = 3) -> list[str]:
    """The team's own phrases that lie closest in meaning to its interests as a whole.

    Counting words does not work here: a team writes a few short sentences, so nearly every word
    occurs once and ties decide.
    """
    vectorizer = CountVectorizer(
        ngram_range=(1, 2), stop_words="english", token_pattern=r"(?u)\b[a-zA-Z][\w+-]+\b"
    )
    try:
        phrases = vectorizer.fit(texts).get_feature_names_out().tolist()
    except ValueError:  # nothing but stop words
        return []
    centre = embedder.embed(texts).mean(axis=0)
    order = np.argsort(-(embedder.embed(phrases) @ centre), kind="stable")
    chosen: list[str] = []
    for phrase in (phrases[i] for i in order):
        # Skip a phrase that repeats a word already shown, to cover more of the team.
        if not set(phrase.split()) & {w for c in chosen for w in c.split()}:
            chosen.append(phrase)
        if len(chosen) == count:
            break
    return chosen
