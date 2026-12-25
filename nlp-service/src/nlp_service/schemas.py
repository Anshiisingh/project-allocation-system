from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator
from pydantic.alias_generators import to_camel

Text = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=8000)]


class ApiModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, extra="forbid")


def _require_unique(ids: list[int], what: str) -> None:
    if len(set(ids)) != len(ids):
        raise ValueError(f"{what} ids must be unique")


class StudentIn(ApiModel):
    id: int
    interests: Text
    skills: list[str] = Field(default_factory=list, max_length=30)


class GroupRequest(ApiModel):
    students: list[StudentIn] = Field(min_length=1, max_length=500)
    team_size: int = Field(ge=2, le=10)
    skill_weight: float = Field(default=0.15, ge=0, le=2)
    seed: int = 0

    @model_validator(mode="after")
    def unique(self):
        _require_unique([s.id for s in self.students], "student")
        return self


class TeamOut(ApiModel):
    student_ids: list[int]
    keywords: list[str]
    cohesion: float
    skill_diversity: float


class GroupResponse(ApiModel):
    teams: list[TeamOut]
    model: str


class TeamIn(ApiModel):
    id: int
    text: Text


class FacultyIn(ApiModel):
    id: int
    expertise: Text
    capacity: int = Field(ge=0, le=100)


class Pair(ApiModel):
    team_id: int
    faculty_id: int


class MatchRequest(ApiModel):
    teams: list[TeamIn] = Field(min_length=1, max_length=500)
    faculty: list[FacultyIn] = Field(min_length=1, max_length=300)
    exclusions: list[Pair] = Field(default_factory=list)
    load_penalty: float = Field(default=0.02, ge=0, le=1)
    protect_weak: bool = Field(default=False, description="Give up some total to lift weak matches")
    pinned: list[Pair] = Field(default_factory=list, description="Teams whose supervisor is fixed")
    current: list[Pair] = Field(
        default_factory=list, description="Supervisors to keep unless a move is worth it"
    )

    @model_validator(mode="after")
    def unique(self):
        _require_unique([t.id for t in self.teams], "team")
        _require_unique([f.id for f in self.faculty], "faculty")
        return self


class Candidate(ApiModel):
    faculty_id: int
    score: float
    matched_area: str


class MatchOut(ApiModel):
    team_id: int
    faculty_id: int
    score: float
    matched_area: str
    rank: int = Field(description="1 means the team got its closest supervisor")
    candidates: list[Candidate] = Field(description="The closest supervisors, best first")


class MatchResponse(ApiModel):
    matches: list[MatchOut]
    model: str


class Change(ApiModel):
    team_id: int
    from_faculty_id: int | None
    to_faculty_id: int
    from_score: float | None
    to_score: float


class BottleneckOut(ApiModel):
    faculty_id: int
    placed: int = Field(description="Teams that would get a supervisor and have none now")
    gain: float = Field(description="Rise in similarity, summed over all other teams")
    changes: list[Change]


class BottleneckResponse(ApiModel):
    without_place: int
    bottlenecks: list[BottleneckOut] = Field(description="Where one more place helps, best first")


class RecommendRequest(ApiModel):
    text: Text
    faculty: list[FacultyIn] = Field(max_length=300)
    limit: int = Field(default=5, ge=1, le=20)


class RecommendResponse(ApiModel):
    recommendations: list[Candidate] = Field(description="Only people with free places, best first")
    model: str


class PanelRequest(ApiModel):
    teams: list[TeamIn] = Field(min_length=1, max_length=250)
    faculty: list[FacultyIn] = Field(min_length=1, max_length=300)
    exclusions: list[Pair] = Field(default_factory=list)
    size: int = Field(ge=1, le=5)
    max_load: int = Field(ge=1, le=20)

    @model_validator(mode="after")
    def unique(self):
        _require_unique([t.id for t in self.teams], "team")
        _require_unique([f.id for f in self.faculty], "faculty")
        return self


class PanelOut(ApiModel):
    team_id: int
    evaluators: list[Candidate]


class PanelResponse(ApiModel):
    panels: list[PanelOut]
    model: str


class TitlesRequest(ApiModel):
    titles: list[Annotated[str, StringConstraints(max_length=500)]] = Field(max_length=300)


class ExpertiseResponse(ApiModel):
    titles: list[str]
    expertise: list[str] = Field(description="Phrases from the titles. A suggestion to edit")


class DocumentResponse(ApiModel):
    text: str


class SummaryRequest(ApiModel):
    text: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200_000)]
    method: Literal["auto", "abstractive", "extractive"] = "auto"
    sentences: int = Field(default=4, ge=1, le=15, description="Used by the extractive method")


class SummarySentence(ApiModel):
    text: str
    source: str
    support: float
    unsupported_numbers: list[str]


class SummaryResponse(ApiModel):
    summary: str
    method: Literal["abstractive", "extractive"]
    model: str
    sentences: list[SummarySentence]
