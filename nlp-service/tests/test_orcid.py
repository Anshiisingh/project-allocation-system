import httpx
import pytest
from fastapi.testclient import TestClient

from nlp_service.main import create_app
from nlp_service.orcid import OrcidError, fetch_titles, is_valid

CARBERRY = "0000-0002-1825-0097"  # ORCID's own fictitious example person


def work(*titles):
    return {"work-summary": [{"title": {"title": {"value": t}}} for t in titles]}


def answering(status=200, json=None):
    seen = []

    def handle(request):
        seen.append(request)
        return httpx.Response(status, json=json)

    client = httpx.Client(transport=httpx.MockTransport(handle))
    client.seen = seen
    return client


@pytest.mark.parametrize(
    "orcid, valid",
    [
        (CARBERRY, True),
        ("0000-0002-1694-233X", True),
        ("0000-0002-1825-0098", False),
        ("0000-0002-1825-0097/../x", False),
        ("", False),
    ],
)
def test_check_digit(orcid, valid):
    assert is_valid(orcid) is valid


def test_one_title_per_work_without_duplicates():
    groups = [
        work("Soil  sensing", "Soil sensing, copy"),
        work("SOIL SENSING"),
        work("Crop models"),
    ]
    client = answering(json={"group": [*groups, {"work-summary": [{"title": None}]}]})
    assert fetch_titles(CARBERRY, client) == ["SOIL SENSING", "Crop models"]
    assert client.seen[0].headers["accept"] == "application/json"


def test_unknown_person_and_broken_answers():
    assert fetch_titles(CARBERRY, answering(404)) is None
    for client in (answering(500), answering(json={"unexpected": 1})):
        with pytest.raises(OrcidError):
            fetch_titles(CARBERRY, client)


def test_endpoint_suggests_phrases_from_the_titles(words):
    client = answering(
        json={"group": [work("Soil sensing on farms"), work("Soil sensing networks")]}
    )
    with TestClient(create_app(embedder=words, orcid_client=client)) as api:
        body = api.get(f"/v1/expertise/{CARBERRY}").json()
        assert len(body["titles"]) == 2 and body["expertise"][0] == "soil sensing"
        assert api.get("/v1/expertise/1234").status_code == 409
    assert len(client.seen) == 1
