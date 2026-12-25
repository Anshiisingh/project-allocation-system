"""Measures grouping and matching on the synthetic cohort, against simple baselines.

    cd nlp-service && uv run python ../eval/run_eval.py

Writes eval/results.json and prints the tables used in the README.
"""

import json
from collections import Counter
from itertools import combinations
from pathlib import Path

import numpy as np
from sklearn.feature_extraction.text import TfidfVectorizer

from nlp_service.config import Settings
from nlp_service.embeddings import MiniLmEmbedder
from nlp_service.grouping import form_teams, team_sizes
from nlp_service.matching import WEAK, assign, similarity

ROOT = Path(__file__).parent.parent
COHORT = ROOT / "core-service/src/main/resources/demo/cohort.json"
TEAM_SIZE = 4
SEEDS = range(10)


class TfidfEmbedder:
    """The keyword baseline: no shared words means no similarity."""

    name = "TF-IDF"

    def __init__(self, corpus: list[str]):
        self._vectorizer = TfidfVectorizer(stop_words="english").fit(corpus)

    def embed(self, texts):
        return self._vectorizer.transform(texts).toarray()


def best_possible_pairs(topics: list[str], sizes: list[int]) -> float:
    """Upper bound for same_topic_pairs: no team can be purer than one drawn from one topic.

    Teams of four cannot all be pure when topics have five students, so 1.0 is out of reach.
    Holds for equal team sizes, which is what this cohort produces.
    """
    size = sizes[0]
    assert set(sizes) == {size}
    same = 0
    for students in Counter(topics).values():
        full, rest = divmod(students, size)
        same += full * size * (size - 1) // 2 + rest * (rest - 1) // 2
    return same / (len(sizes) * size * (size - 1) // 2)


def same_topic_pairs(teams: list[list[int]], topics: list[str]) -> float:
    """Share of teammate pairs who were given the same hidden topic."""
    pairs = [(a, b) for team in teams for a, b in combinations(team, 2)]
    return float(np.mean([topics[a] == topics[b] for a, b in pairs]))


def retrieval(scores: np.ndarray, wanted: list[str], offered: list[str], keep: list[int]) -> dict:
    ranks = []
    for row in keep:
        # Ties count against the method: equal scores rank behind everything they tie with.
        right = [f for f, topic in enumerate(offered) if topic == wanted[row]]
        wrong = [f for f in range(len(offered)) if f not in right]
        best = scores[row, right].max()
        ranks.append(1 + int((scores[row, wrong] >= best - 1e-9).sum()))
    return {
        "top1": float(np.mean([r == 1 for r in ranks])),
        "mrr": float(np.mean([1 / r for r in ranks])),
        "n": len(ranks),
    }


def greedy(scores: np.ndarray, capacities: list[int]) -> list[int]:
    left, chosen = list(capacities), []
    for row in scores:
        pick = max((f for f in range(len(left)) if left[f] > 0), key=lambda f: row[f])
        left[pick] -= 1
        chosen.append(pick)
    return chosen


def main() -> None:
    cohort = json.loads(COHORT.read_text())
    students, faculty = cohort["students"], cohort["faculty"]
    texts = [s["interests"] for s in students]
    topics = [s["topic"] for s in students]
    skills = [s["skills"] for s in students]
    expertise = [f["expertise"] for f in faculty]
    offered = [f["topic"] for f in faculty]
    everyone = range(len(students))

    minilm = MiniLmEmbedder(Settings().model_dir)
    embedders = {"MiniLM": minilm, "TF-IDF": TfidfEmbedder(texts + expertise)}
    results: dict = {"supervisor_retrieval": {}, "grouping": {}, "assignment": {}}

    for name, embedder in embedders.items():
        scores = similarity(embedder, texts, expertise).scores
        results["supervisor_retrieval"][name] = {
            wording: retrieval(
                scores,
                topics,
                offered,
                [i for i in everyone if students[i]["wording"] == wording],
            )
            for wording in ("direct", "paraphrased")
        }

    def grouping(embedder, weight: float) -> dict:
        runs = [form_teams(embedder.embed(texts), skills, TEAM_SIZE, weight, s) for s in SEEDS]
        purity = [same_topic_pairs([t.members for t in run], topics) for run in runs]
        return {
            "same_topic_pairs": float(np.mean(purity)),
            "sd_over_seeds": float(np.std(purity)),
            "skill_diversity": float(np.mean([t.skill_diversity for run in runs for t in run])),
        }

    for weight in (0.0, 0.15, 0.5):
        results["grouping"][f"MiniLM, skill weight {weight}"] = grouping(minilm, weight)
    results["grouping"]["TF-IDF, skill weight 0.0"] = grouping(embedders["TF-IDF"], 0.0)

    rng = np.random.default_rng(0)
    sizes = team_sizes(len(students), TEAM_SIZE)
    shuffled = [np.split(rng.permutation(len(students)), np.cumsum(sizes)[:-1]) for _ in range(200)]
    results["grouping"]["Random teams"] = {
        "same_topic_pairs": float(np.mean([same_topic_pairs(t, topics) for t in shuffled])),
        "sd_over_seeds": float(np.std([same_topic_pairs(t, topics) for t in shuffled])),
        "skill_diversity": float(
            np.mean([len({s for m in t for s in skills[m]}) / 8 for ts in shuffled for t in ts])
        ),
    }

    results["grouping"]["Best possible"] = {"same_topic_pairs": best_possible_pairs(topics, sizes)}

    # End to end: real teams, tight capacity (one team each), optimal versus one-by-one.
    outcomes: dict[str, list] = {
        "Optimal": [],
        "Optimal, protecting weak matches": [],
        "One team at a time": [],
    }
    for seed in SEEDS:
        teams = form_teams(minilm.embed(texts), skills, TEAM_SIZE, 0.15, seed)
        team_texts = ["\n".join(texts[m] for m in t.members) for t in teams]
        scores = similarity(minilm, team_texts, expertise).scores
        capacities = [1] * len(faculty)
        for name, chosen in {
            "Optimal": assign(scores, capacities),
            "Optimal, protecting weak matches": assign(scores, capacities, protect_weak=True),
            "One team at a time": greedy(scores, capacities),
        }.items():
            got = [scores[t, f] for t, f in enumerate(chosen)]
            fits = [
                offered[f] in {topics[m] for m in teams[t].members} for t, f in enumerate(chosen)
            ]
            weak = sum(s < WEAK for s in got)
            outcomes[name].append((np.mean(got), np.min(got), np.mean(fits), weak))
    for name, rows in outcomes.items():
        mean, worst, fit, weak = np.mean(rows, axis=0)
        results["assignment"][name] = {
            "mean_similarity": float(mean),
            "worst_team_similarity": float(worst),
            "weak_matches": float(weak),
            "supervisor_shares_a_member_topic": float(fit),
        }

    (Path(__file__).parent / "results.json").write_text(json.dumps(results, indent=2) + "\n")
    print(json.dumps(results, indent=1))


if __name__ == "__main__":
    main()
