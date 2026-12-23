import numpy as np
import pytest
from hypothesis import given, settings
from hypothesis import strategies as st

from nlp_service.grouping import cohesion, form_teams, keywords, skill_diversity, team_sizes


@given(st.integers(1, 400), st.integers(1, 10))
def test_sizes_cover_everyone_within_the_limit(students, team_size):
    sizes = team_sizes(students, team_size)
    assert sum(sizes) == students
    assert max(sizes) <= team_size
    assert max(sizes) - min(sizes) <= 1


@settings(max_examples=40, deadline=None)
@given(st.integers(1, 30), st.integers(2, 6), st.integers(0, 10_000))
def test_every_student_is_in_exactly_one_team(count, team_size, seed):
    rng = np.random.default_rng(seed)
    vectors = rng.normal(size=(count, 8))
    vectors /= np.linalg.norm(vectors, axis=1, keepdims=True)
    skills = [rng.choice(["java", "python", "sql"], size=2).tolist() for _ in range(count)]
    teams = form_teams(vectors, skills, team_size, 0.2, seed)
    assert sorted(m for t in teams for m in t.members) == list(range(count))
    assert sorted(len(t.members) for t in teams) == sorted(team_sizes(count, team_size))


def test_students_with_the_same_interest_end_up_together(words):
    texts = ["crop soil farm", "bank fraud money", "robot arm motor"] * 3
    teams = form_teams(words.embed(texts), [[]] * 9, 3, 0.0)
    assert sorted(t.members for t in teams) == [[0, 3, 6], [1, 4, 7], [2, 5, 8]]


def test_skill_weight_mixes_skills_when_interests_are_equal(words):
    texts = ["same interest"] * 4
    skills = [["java"], ["java"], ["python"], ["python"]]
    teams = form_teams(words.embed(texts), skills, 2, 0.5)
    assert all(t.skill_diversity == 1.0 for t in teams)


def test_identical_students_and_same_seed_are_handled(words):
    texts = ["identical"] * 7
    first = form_teams(words.embed(texts), [[]] * 7, 3, 0.1, seed=5)
    assert first == form_teams(words.embed(texts), [[]] * 7, 3, 0.1, seed=5)


def test_metrics():
    similarity = np.array([[1.0, 0.5, 0.1], [0.5, 1.0, 0.3], [0.1, 0.3, 1.0]])
    assert cohesion([0, 1, 2], similarity) == pytest.approx(0.3)
    assert cohesion([0], similarity) == 1.0
    assert skill_diversity([0, 1], [frozenset("ab"), frozenset("bc")]) == pytest.approx(3 / 4)
    assert skill_diversity([0], [frozenset()]) == 0.0


def test_keywords_come_from_the_text_without_repeating(words):
    found = keywords(words, ["soil sensors for the farm", "soil sensors in fields"])
    assert found[0] == "soil sensors"
    assert len({w for k in found for w in k.split()}) == sum(len(k.split()) for k in found)
    assert keywords(words, ["the and of"]) == []
