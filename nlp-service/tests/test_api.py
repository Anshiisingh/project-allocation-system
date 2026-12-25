import pytest
from fastapi.testclient import TestClient

from nlp_service.main import create_app
from nlp_service.summarize import AbstractiveUnavailable


class NoWriter:
    name = "missing"

    def count_tokens(self, text):
        raise AbstractiveUnavailable("not installed")

    summarize = count_tokens


@pytest.fixture
def client(words):
    with TestClient(create_app(embedder=words, abstractive=NoWriter())) as client:
        yield client


def test_groups(client):
    students = [
        {"id": 10 + i, "interests": text, "skills": ["java"]}
        for i, text in enumerate(["crop farm", "bank fraud", "crop farm", "bank fraud"])
    ]
    body = client.post("/v1/groups", json={"students": students, "teamSize": 2}).json()
    assert sorted(t["studentIds"] for t in body["teams"]) == [[10, 12], [11, 13]]


def test_matches_explain_themselves(client):
    body = {
        "teams": [{"id": 1, "text": "crop farm sensors"}, {"id": 2, "text": "crop farm drones"}],
        "faculty": [
            {"id": 7, "expertise": "crop farm sensors, soil", "capacity": 1},
            {"id": 8, "expertise": "bank fraud", "capacity": 1},
        ],
    }
    matches = client.post("/v1/matches", json=body).json()["matches"]
    assert [(m["teamId"], m["facultyId"], m["rank"]) for m in matches] == [(1, 7, 1), (2, 8, 2)]
    assert matches[0]["matchedArea"] == "crop farm sensors"
    assert matches[1]["candidates"][0]["facultyId"] == 7

    body["faculty"][1]["capacity"] = 0
    response = client.post("/v1/matches", json=body)
    assert response.status_code == 409 and "2 teams" in response.json()["detail"]


def test_what_if_and_bottlenecks(client):
    body = {
        "teams": [{"id": 1, "text": "crop farm"}, {"id": 2, "text": "crop farm drones"}],
        "faculty": [
            {"id": 7, "expertise": "crop farm", "capacity": 1},
            {"id": 8, "expertise": "bank fraud", "capacity": 1},
        ],
    }
    pinned = {**body, "pinned": [{"teamId": 2, "facultyId": 7}]}
    matches = client.post("/v1/matches", json=pinned).json()["matches"]
    assert [(m["teamId"], m["facultyId"]) for m in matches] == [(1, 8), (2, 7)]

    answer = client.post("/v1/bottlenecks", json=body).json()
    assert answer["withoutPlace"] == 0
    (first,) = answer["bottlenecks"]
    assert (first["facultyId"], first["placed"]) == (7, 0)
    change = first["changes"][0]
    assert (change["teamId"], change["fromFacultyId"], change["toFacultyId"]) == (2, 8, 7)

    body["faculty"].pop()
    answer = client.post("/v1/bottlenecks", json=body).json()
    assert answer["withoutPlace"] == 1 and answer["bottlenecks"][0]["placed"] == 1


def test_recommends_the_closest_people_with_free_places(client):
    faculty = [
        {"id": 7, "expertise": "crop farm sensors", "capacity": 0},
        {"id": 8, "expertise": "bank fraud, crop farm", "capacity": 1},
        {"id": 9, "expertise": "bank fraud", "capacity": 1},
        {"id": 10, "expertise": "crop farm", "capacity": 2},
    ]
    body = {"text": "crop farm sensors", "faculty": faculty, "limit": 2}
    found = client.post("/v1/recommendations", json=body).json()["recommendations"]
    assert [r["facultyId"] for r in found] == [10, 8]
    assert found[1]["matchedArea"] == "crop farm"

    full = {**body, "faculty": faculty[:1]}
    assert client.post("/v1/recommendations", json=full).json()["recommendations"] == []


def test_expertise_from_pasted_titles(client):
    body = {"titles": ["Soil  sensors for farms", "", "Soil sensors for farms"]}
    found = client.post("/v1/expertise", json=body).json()
    assert found["titles"] == ["Soil sensors for farms"] and found["expertise"]
    assert client.post("/v1/expertise", json={"titles": []}).json()["expertise"] == []


def test_panels_have_different_people_and_skip_the_supervisor(client):
    body = {
        "teams": [{"id": 1, "text": "crop farm"}],
        "faculty": [{"id": i, "expertise": "crop farm", "capacity": 0} for i in (7, 8, 9)],
        "exclusions": [{"teamId": 1, "facultyId": 7}],
        "size": 2,
        "maxLoad": 1,
    }
    panels = client.post("/v1/panels", json=body).json()["panels"]
    assert sorted(e["facultyId"] for e in panels[0]["evaluators"]) == [8, 9]
    assert client.post("/v1/panels", json={**body, "size": 3}).status_code == 409


def test_summary_says_which_method_it_used(client):
    text = "The robot arm sorts parts on a belt. The robot arm uses a camera to see parts."
    assert client.post("/v1/summaries", json={"text": text}).json()["method"] == "extractive"
    strict = client.post("/v1/summaries", json={"text": text, "method": "abstractive"})
    assert strict.status_code == 503


@pytest.mark.parametrize(
    "path, body",
    [
        ("/v1/groups", {"students": [], "teamSize": 3}),
        ("/v1/groups", {"students": [{"id": 1, "interests": "  "}], "teamSize": 3}),
        ("/v1/groups", {"students": [{"id": 1, "interests": "a"}] * 2, "teamSize": 3}),
        ("/v1/summaries", {"text": ""}),
    ],
)
def test_bad_input_is_rejected(client, path, body):
    assert client.post(path, json=body).status_code == 422
