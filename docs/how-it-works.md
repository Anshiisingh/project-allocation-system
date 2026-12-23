# How it works, and why

## Two services

Spring Boot owns the data, the rules and the people. FastAPI owns the models. The NLP service keeps
no state: it receives text and numbers and returns a proposal, so it can be restarted, scaled or
replaced without touching data. Student and supervisor profiles are
sent without names or email addresses; report text is sent as written.

## Embeddings

`all-MiniLM-L6-v2` turns a text into 384 numbers, so that texts with similar meaning point in
similar directions. The cosine between two vectors is the similarity used everywhere. It runs on
ONNX Runtime, which avoids installing PyTorch, and the download is verified against a pinned SHA-256.

Averaging the token vectors must skip padding. Otherwise a text's vector would depend on which other
texts happened to be in the same batch. There is a test for this.

## Grouping (`grouping.py`)

Ordinary k-means makes clusters of any size, but teams need to be even.

1. **Balanced k-means.** Each team has a fixed number of seats. Putting students in seats is an
   assignment problem, solved exactly in every iteration. It starts from eight different seedings and
   keeps the best result.
2. **Swaps.** Two students trade teams whenever that raises
   `cohesion + skill_weight × skill diversity`. Cohesion is the mean similarity between teammates.
   Skill diversity is the number of different skills divided by the number listed.

This finds a good grouping, not a provably best one.

**Naming a team.** The first version picked frequent words (class-based TF-IDF). Students write one
sentence each, so almost every word occurs once, ties were broken alphabetically, and teams were
called things like "day, ahead, cutting". Now the team's own phrases are ranked by how close they are
to the team's average meaning.

## Matching (`matching.py`)

Every supervisor has as many seats as free places, and the Hungarian algorithm finds the assignment
with the highest total similarity. A property test compares it with brute force on small cases.

- **Spreading the load.** A supervisor's second seat costs 0.02 more, the third 0.04, and so on. When
  two supervisors fit about equally well, the one with less work gets the team.
- **Capacity is shared** between all open rounds.
- **Tried and dropped.** Mixing in the similarity to each single expertise area did not help: 17
  instead of 18 of the 24 paraphrased interests found the right field. It is now used only to say which
  area matched.

## Summaries (`summarize.py`)

- **Extractive:** picks the most central sentences and avoids picking similar ones twice. It cannot
  invent anything, but it can leave out context.
- **Abstractive:** DistilBART writes new sentences. Long reports are split at sentence boundaries,
  summarised in parts, and then once more as a whole.

The response always says which method was used. Each sentence comes with its closest source sentence
and any number that the report does not contain. This catches invented figures. It does not catch a
wrong statement without numbers, or a real number used wrongly, so the full report is one click away.

## The life of a round

`DRAFT → GROUPED → MATCHED → ACTIVE → CLOSED`

`AllocationRound.require` is the only check of the current state, and every change calls it.

**Races.** NLP calls take seconds, so no transaction is open while they run. The service reads what it
needs, calls the model, then takes a lock and checks everything again. If a coordinator chose a
supervisor in the meantime, the result is refused instead of overwriting that choice. Every change
locks the round first and only then reads what it depends on. Spending supervisor capacity also locks
the supervisors, because capacity crosses rounds. Both situations have tests.

**Privacy.** Students see their own team, supervisors the teams proposed to them. Anything else is
reported as "not found", so ids reveal nothing. Match scores are shown to coordinators only.

**Summaries run after the commit**, on another thread. If that fails, the report is safe and the
summary can be requested again. If the service stops in the middle, the summary stays pending until
someone requests it again through `POST /api/reports/{id}/summary`.
