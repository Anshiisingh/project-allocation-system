import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

import numpy as np
from fastapi import FastAPI, HTTPException, Request

from . import grouping, matching, summarize
from .config import Settings
from .embeddings import Embedder, MiniLmEmbedder
from .schemas import (
    Candidate,
    GroupRequest,
    GroupResponse,
    MatchOut,
    MatchRequest,
    MatchResponse,
    SummaryRequest,
    SummaryResponse,
    SummarySentence,
    TeamOut,
)

log = logging.getLogger("uvicorn.error")


def create_app(
    embedder: Embedder | None = None,
    abstractive: summarize.AbstractiveModel | None = None,
) -> FastAPI:
    settings = Settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        app.state.embedder = embedder or MiniLmEmbedder(settings.model_dir)
        app.state.abstractive = abstractive or summarize.DistilBart(
            settings.summary_model, settings.summary_revision
        )
        yield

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
        team_index = {t.id: i for i, t in enumerate(body.teams)}
        faculty_index = {f.id: i for i, f in enumerate(body.faculty)}
        excluded = {
            (team_index[e.team_id], faculty_index[e.faculty_id])
            for e in body.exclusions
            if e.team_id in team_index and e.faculty_id in faculty_index
        }
        try:
            chosen = matching.assign(
                similarity.scores, [f.capacity for f in body.faculty], excluded, body.load_penalty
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
                    candidates=[candidate(team, m) for m in order[:3]],
                    **candidate(team, member).model_dump(),
                )
            )
        return MatchResponse(matches=result, model=model.name)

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
