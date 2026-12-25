# How it works, and why

## Two services

Spring Boot owns the data, the rules and the people, and serves the React pages. FastAPI owns the models. The NLP service keeps
no state: it receives text and numbers and returns a proposal, so it can be restarted, scaled or
replaced without touching data. Student and supervisor profiles are
sent without names or email addresses; report text is sent as written.

## Embeddings

`all-MiniLM-L6-v2` turns a text into 384 numbers, so that texts with similar meaning point in
similar directions. The cosine between two vectors is the similarity used everywhere. It runs on
ONNX Runtime, which avoids installing PyTorch, and the download is verified against a pinned SHA-256.

Averaging the token vectors must skip padding. Otherwise a text's vector would depend on which other
texts happened to be in the same batch. There is a test for this.

The model reads at most 256 word pieces, about 1000 characters. When a team is described by its
members' own ideas, each member therefore gets an equal share of 1000 characters. Otherwise the first
long idea would speak for everyone.

## Students choosing first (`SelectionService`)

This phase is optional, and ends at a deadline the coordinator sets.

- **Recommendations** compare the idea with every supervisor who has a free place and has not declined
  this student, and show the best five.
- **One request at a time.** A partial unique index enforces it, not only the code. A request does not
  reserve a place. The place is taken when the supervisor approves, under the same lock that protects
  matching, so two approvals can never share the last one.
- **An approved request is a team of one** with a topic and an accepted supervisor. Everything after
  that, from reports to panels, treats it like any other team.
- **The deadline is read from the database** every 30 seconds, so a restart loses nothing. Open
  requests expire, the remaining students are grouped, and the teams are matched. If the NLP service is
  down, the round waits and the next check tries again. If there are too few places, the teams are kept
  and the history says why they were not matched.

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

## Questioning the result (`InsightService`, `matching.py`)

**Protecting weak matches.** Below a similarity of 0.25, every missing point counts four times instead
of once, so the Hungarian algorithm moves a good match when that helps a bad one enough. Raising the
single worst match as far as possible was tried first and dropped: the worst rose from 0.09 to 0.17,
but there were more weak matches (2.7 instead of 1.9 of 15) and fewer supervisors from the right field
(81% instead of 90%), because everyone else paid for one team. The choice is stored with the round,
so a team that is matched again after a refusal is treated the same way.

**What if.** The wanted pair is fixed and everything else is solved again. Staying with the present
supervisor is worth 0.02, so teams do not move for a gain nobody would notice. Only proposals made by
the system can move. Accepted supervisors, students' own choices and earlier choices by hand stay,
unless the question is about that very team. To make the changes, the client sends back the moves it
was shown. The service solves again, and refuses if the answer or any proposal is different by then.

**Bottlenecks.** The matching is solved once with the present places, and once more for each supervisor with one extra
place. The two are compared with each other, not with the proposals on the page, which can differ after
refusals. The difference is exact, and it includes chains: a place with one person can help a team that
would end up with another. When places are short, getting one more team placed counts before fit. For
250 teams and 300 supervisors this took about 0.6 seconds. Brute force confirms the answers in small
random cases.

## Evaluation panels (`assign_panels`)

A panel needs several different people, and the Hungarian algorithm could give one person two seats on
the same panel. So this is a small integer program, solved with HiGHS through SciPy: maximise
similarity, exactly `size` evaluators per team, never the supervisor, and at most an even share of
panels plus one. A person's next panel always costs a little more than the last. This too is compared
with brute force in a property test.

Marks are independent: panel members see only their own, the supervisor sees none, and students see
them when the round closes. Panels cannot change after the first mark.

## Expertise from publications (`orcid.py`)

The public ORCID API lists a person's works. The phrases closest to the average meaning of the titles
are suggested as expertise, with the same function that names teams. Titles copied from Google Scholar,
Scopus or a CV work the same way. The supervisor or a coordinator edits the suggestion before saving, because titles also hold words like "workshop" and "report".

## Uploaded reports (`documents.py`)

The type of a file is decided by its content, not its name. Text is read with pypdf or python-docx,
with limits on size, pages and unpacked size. Scanned, protected and damaged files are refused with a
reason. The original is kept for the supervisor and is only ever sent as a download, so an uploaded
file cannot run as a page of the site.

## Summaries (`summarize.py`)

- **Extractive:** picks the most central sentences and avoids picking similar ones twice. It cannot
  invent anything, but it can leave out context.
- **Abstractive:** DistilBART writes new sentences. Long reports are split at sentence boundaries,
  summarised in parts, and then once more as a whole. The published weights are in Python's pickle
  format, which can run code when loaded, so the safetensors conversion is used, at a pinned commit.

The response always says which method was used. Each sentence comes with its closest source sentence
and any number that the report does not contain. This catches invented figures. It does not catch a
wrong statement without numbers, or a real number used wrongly, so the full report is one click away.

## The life of a round

`DRAFT → (SELECTING) → GROUPED → MATCHED → ACTIVE → CLOSED`

`AllocationRound.require` is the only check of the current state, and every change calls it.

**Races.** NLP calls take seconds, so no transaction is open while they run. The service reads what it
needs, calls the model, then takes a lock and checks everything again. If a coordinator chose a
supervisor in the meantime, the result is refused instead of overwriting that choice. Every change
locks the round first and only then reads what it depends on. Spending supervisor capacity also locks
the supervisors, because capacity crosses rounds. Both situations have tests.

**Privacy.** Students see their own team, supervisors the teams proposed to them. Anything else is
reported as "not found", so ids reveal nothing. The scores of a team's match are
shown to coordinators only. Students see scores for their own idea, and supervisors read an idea once
they are asked.

**Summaries run after the commit**, on another thread. If that fails, the report is safe and the
summary can be requested again. Two summaries are written at a time, so a whole class submitting on
the same evening makes a queue instead of an overloaded server. A restart picks the queue up again.
