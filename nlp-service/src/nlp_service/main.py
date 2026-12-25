import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Annotated

import httpx
import numpy as np
from fastapi import Body, FastAPI, HTTPException, Request

from . import documents, grouping, matching, orcid, summarize
from .config import Settings
from .embeddings import Embedder, MiniLmEmbedder
from .schemas import (
    BottleneckOut,
    BottleneckResponse,
    Candidate,
    Change,
    DocumentResponse,
    ExpertiseResponse,
    FacultyIn,
    GroupRequest,
    GroupResponse,
    MatchOut,
    MatchRequest,
    MatchResponse,
    Pair,
    PanelOut,
    PanelRequest,
    PanelResponse,
    RecommendRequest,
    RecommendResponse,
    SummaryRequest,
    SummaryResponse,
    SummarySentence,
    TeamIn,
    TeamOut,
    TitlesRequest,
)

log = logging.getLogger("uvicorn.error")


def _indices(
    pairs: list[Pair], teams: list[TeamIn], faculty: list[FacultyIn]
) -> set[tuple[int, int]]:
    team_index = {t.id: i for i, t in enumerate(teams)}
    faculty_index = {f.id: i for i, f in enumerate(faculty)}
    return {
        (team_index[e.team_id], faculty_index[e.faculty_id])
        for e in pairs
        if e.team_id in team_index and e.faculty_id in faculty_index
    }


def create_app(
    embedder: Embedder | None = None,
    abstractive: summarize.AbstractiveModel | None = None,
    orcid_client: httpx.Client | None = None,
) -> FastAPI:
    settings = Settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        app.state.embedder = embedder or MiniLmEmbedder(settings.model_dir)
        app.state.abstractive = abstractive or summarize.DistilBart(
            settings.summary_model, settings.summary_revision
        )
        app.state.orcid = orcid_client or httpx.Client(timeout=15)
        yield
        app.state.orcid.close()

    app = FastAPI(title="Project allocation: NLP service", version="0.1.0", lifespan=lifespan)

    # Plain "def" endpoints: FastAPI runs them in a thread pool, so model inference does not
    # block the event loop or the health check.

    @app.get("/health")
    def health(request: Request) -> dict[str, str]:
        return {"status": "ok", "embeddingModel": request.app.state.embedder.name}

    @app.post("/v1/groups")
    def groups(body: GroupRequest, request: Request) -> GroupResponse:
        model: Embedder = request.app.state.embedder
        texts = [s.interests for s in body.students]
        teams = grouping.form_teams(
            vectors=model.embed(texts),
            skills=[s.skills for s in body.students],
            team_size=body.team_size,
            skill_weight=body.skill_weight,
            seed=body.seed,
        )
        return GroupResponse(
            model=model.name,
            teams=[
                TeamOut(
                    student_ids=[body.students[m].id for m in team.members],
                    keywords=grouping.keywords(model, [texts[m] for m in team.members]),
                    cohesion=team.cohesion,
                    skill_diversity=team.skill_diversity,
                )
                for team in teams
            ],
        )

    @app.post("/v1/matches")
    def matches(body: MatchRequest, request: Request) -> MatchResponse:
        model: Embedder = request.app.state.embedder
        similarity = matching.similarity(
            model, [t.text for t in body.teams], [f.expertise for f in body.faculty]
        )
        excluded = _indices(body.exclusions, body.teams, body.faculty)
        try:
            chosen = matching.assign(
                similarity.scores,
                [f.capacity for f in body.faculty],
                excluded,
                body.load_penalty,
                body.protect_weak,
                pinned=dict(_indices(body.pinned, body.teams, body.faculty)),
                current=dict(_indices(body.current, body.teams, body.faculty)),
            )
        except matching.Infeasible as error:
            raise HTTPException(status_code=409, detail=str(error)) from error

        def candidate(team: int, member: int) -> Candidate:
            return Candidate(
                faculty_id=body.faculty[member].id,
                score=float(similarity.scores[team, member]),
                matched_area=similarity.best_area[team][member],
            )

        result = []
        for team, member in enumerate(chosen):
            order = np.argsort(-similarity.scores[team], kind="stable").tolist()
            result.append(
                MatchOut(
                    team_id=body.teams[team].id,
                    rank=order.index(member) + 1,
                    candidates=[candidate(team, m) for m in order[:5]],
                    **candidate(team, member).model_dump(),
                )
            )
        return MatchResponse(matches=result, model=model.name)

    @app.post("/v1/bottlenecks")
    def bottlenecks(body: MatchRequest, request: Request) -> BottleneckResponse:
        """Where one more place would help the most, for the same input as a match."""
        model: Embedder = request.app.state.embedder
        scores = matching.similarity(
            model, [t.text for t in body.teams], [f.expertise for f in body.faculty]
        ).scores
        missing, found = matching.bottlenecks(
            scores,
            [f.capacity for f in body.faculty],
            _indices(body.exclusions, body.teams, body.faculty),
            body.load_penalty,
            body.protect_weak,
        )

        def change(team: int, before: int | None, after: int) -> Change:
            return Change(
                team_id=body.teams[team].id,
                from_faculty_id=None if before is None else body.faculty[before].id,
                to_faculty_id=body.faculty[after].id,
                from_score=None if before is None else float(scores[team, before]),
                to_score=float(scores[team, after]),
            )

        return BottleneckResponse(
            without_place=missing,
            bottlenecks=[
                BottleneckOut(
                    faculty_id=body.faculty[b.member].id,
                    placed=b.placed,
                    gain=b.gain,
                    changes=[change(*c) for c in b.changes],
                )
                for b in found[:5]
            ],
        )

    @app.post("/v1/recommendations")
    def recommendations(body: RecommendRequest, request: Request) -> RecommendResponse:
        """The best supervisors for one project idea. Nobody is assigned."""
        model: Embedder = request.app.state.embedder
        free = [f for f in body.faculty if f.capacity > 0]
        found = []
        if free:
            similarity = matching.similarity(model, [body.text], [f.expertise for f in free])
            scores = similarity.scores[0]
            found = [
                Candidate(
                    faculty_id=free[f].id,
                    score=float(scores[f]),
                    matched_area=similarity.best_area[0][f],
                )
                for f in np.argsort(-scores, kind="stable")[: body.limit]
            ]
        return RecommendResponse(recommendations=found, model=model.name)

    @app.post("/v1/panels")
    def panels(body: PanelRequest, request: Request) -> PanelResponse:
        model: Embedder = request.app.state.embedder
        similarity = matching.similarity(
            model, [t.text for t in body.teams], [f.expertise for f in body.faculty]
        )
        try:
            chosen = matching.assign_panels(
                similarity.scores,
                body.size,
                body.max_load,
                _indices(body.exclusions, body.teams, body.faculty),
            )
        except matching.Infeasible as error:
            raise HTTPException(status_code=409, detail=str(error)) from error
        return PanelResponse(
            model=model.name,
            panels=[
                PanelOut(
                    team_id=body.teams[t].id,
                    evaluators=[
                        Candidate(
                            faculty_id=body.faculty[f].id,
                            score=float(similarity.scores[t, f]),
                            matched_area=similarity.best_area[t][f],
                        )
                        for f in members
                    ],
                )
                for t, members in enumerate(chosen)
            ],
        )

    @app.get("/v1/expertise/{orcid_id}")
    def expertise(orcid_id: str, request: Request) -> ExpertiseResponse:
        if not orcid.is_valid(orcid_id):
            raise HTTPException(status_code=409, detail="That is not a valid ORCID iD")
        try:
            titles = orcid.fetch_titles(orcid_id, request.app.state.orcid)
        except orcid.OrcidError as error:
            log.warning("ORCID lookup failed: %s", error)
            raise HTTPException(status_code=502, detail="ORCID could not be reached") from error
        if titles is None:
            raise HTTPException(status_code=409, detail="Nobody has this ORCID iD")
        found = grouping.keywords(request.app.state.embedder, titles, count=8) if titles else []
        return ExpertiseResponse(titles=titles, expertise=found)

    @app.post("/v1/expertise")
    def expertise_from_titles(body: TitlesRequest, request: Request) -> ExpertiseResponse:
        """For titles copied from Google Scholar, Scopus or a CV."""
        cleaned = (" ".join(title.split()) for title in body.titles)
        titles = list(dict.fromkeys(title for title in cleaned if title))
        found = grouping.keywords(request.app.state.embedder, titles, count=8) if titles else []
        return ExpertiseResponse(titles=titles, expertise=found)

    @app.post("/v1/documents")
    def read_document(
        content: Annotated[bytes, Body(media_type="application/octet-stream")],
    ) -> DocumentResponse:
        try:
            return DocumentResponse(text=documents.read(content))
        except documents.Unreadable as error:
            raise HTTPException(status_code=409, detail=str(error)) from error

    @app.post("/v1/summaries")
    def summaries(body: SummaryRequest, request: Request) -> SummaryResponse:
        model: Embedder = request.app.state.embedder
        writer: summarize.AbstractiveModel = request.app.state.abstractive
        summary, method, name = None, "extractive", model.name
        if body.method != "extractive":
            try:
                summary = summarize.abstractive_summary(writer, body.text)
                method, name = "abstractive", writer.name
            except summarize.AbstractiveUnavailable as error:
                if body.method == "abstractive":
                    raise HTTPException(
                        status_code=503, detail="The abstractive model is not available"
                    ) from error
                log.warning("Abstractive model unavailable, using extractive: %s", error)
        if summary is None:
            summary = summarize.extractive_summary(model, body.text, body.sentences)
        return SummaryResponse(
            summary=summary,
            method=method,
            model=name,
            sentences=[
                SummarySentence(**vars(s)) for s in summarize.check(model, summary, body.text)
            ],
        )

    return app


app = create_app()
