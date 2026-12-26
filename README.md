# Project Allocation and Faculty Mapping

**Helps students find a supervisor for their idea, forms teams for everyone else, matches them by
meaning rather than keywords, and summarises their reports, with a person in charge of every
decision.**

![A student's idea and the supervisors who fit it best](docs/img/student.png)

Allocating final-year projects by hand is slow, and it is hard to see whether the result is any
good. This system takes a class from enrolment to final report. Students can first ask a supervisor
themselves. After the deadline it proposes teams and supervisors for the rest, explains each
proposal, lets supervisors decline and coordinators override, forms evaluation panels, and keeps a
history.

## About this repository

This is an implementation of the system described in our paper:

> S. Goel, A. Singh, K. Singla and S. Jhingran, "Smart System for Project Allocation and Mapping with
> Faculty Recommendation and Transformer-Based Report Summarization: A Proposed Approach," *2026 2nd
> International Conference on Cognitive Computing in Engineering, Communications, Sciences and
> Biomedical Health Informatics (IC3ECSBHI)*, 2026, pp. 340–345.
> [doi:10.1109/IC3ECSBHI67834.2026.11468873](https://doi.org/10.1109/IC3ECSBHI67834.2026.11468873)

The university project behind the paper was a team project. I did most of the Python recommendation and AI work, and Sankalp
Goel did the Java part. His
[repository of the team's prototype](https://github.com/SankalpGoel/smart_system_for_project_allocation_and_mapping)
is public. This repository is a separate implementation. It has the same features, but no
code from the prototype, and adds
[a way to question the result](#questioning-the-result).

From the paper it covers the four modules named in the abstract: faculty recommendation, student
grouping, evaluation panels and abstractive report summaries. The paper also uses Google Scholar and
institutional records. Here, publications are read from ORCID, and titles from Google Scholar or
Scopus can be pasted in, because Google Scholar has no public API and Scopus needs a paid key. I have
no access to a university's records. The design choices and every number below belong to this
implementation
and are **not** results from the paper.

## How it works

```mermaid
flowchart LR
    UI[React pages] --> Core
    subgraph Core[core-service: Spring Boot]
      R[Round life cycle] --> V[Checks every proposal]
    end
    Core --> DB[(PostgreSQL)]
    T[Deadline check] --> R
    Core --> NLP
    subgraph NLP[nlp-service: FastAPI]
      E[MiniLM sentence embeddings] --> G[Team grouping]
      E --> F[Top 5 for one idea]
      E --> M[Supervisors and panels]
      D[PDF and Word] --> S
      B[DistilBART] --> S[Report summaries]
      E --> S
    end
```

| Step | What happens |
| --- | --- |
| **Choose** (optional) | Until a deadline, a student describes an idea, sees the five closest supervisors with free places, and asks one at a time. An approved request becomes a project at once. |
| **Group** | At the deadline, everyone without a supervisor is placed automatically. Their ideas, or else their interests, become sentence embeddings. A balanced k-means, whose assignment step is solved exactly, keeps team sizes even. Swaps then trade a little shared interest for more varied skills. |
| **Match** | Teams and supervisors are compared by meaning. All teams are assigned at once with the Hungarian algorithm, within each supervisor's capacity. |
| **Decide** | Supervisors accept or decline. A decline is remembered, and only the open teams are matched again. Coordinators can swap students or choose a supervisor, with a reason. |
| **Report** | Proposal, mid-term and final reports, as PDF, Word or text, each approved before the next. Every report is summarised in the background, and each summary sentence is shown next to the report sentence it is closest to. |
| **Evaluate** | Each team gets a panel of people who know the field but do not supervise the team, with the work spread evenly. Panel members mark the final report without seeing each other's marks. |

| Who | What they can do |
| --- | --- |
| **Student** | Save an idea, get recommendations, send or withdraw a request, follow its status, propose a team topic, upload reports and read the summaries. |
| **Supervisor** | Answer requests and proposals, see their workload, edit their profile and capacity, get expertise suggested from publications, review reports, mark as an evaluator. |
| **Coordinator** | See workload and team status, manage people, set the deadline, form and change teams, choose supervisors by hand, form panels, read the history. |

### Questioning the result

An allocation affects people, so "the algorithm decided" is not a good answer. The similar systems I
read about show a score or a finished list. Here a coordinator can also ask three things:

- **Is there a fairer way?** The best overall fit can leave one team with a poor match. A second way
  to match gives up some of the total to help the weakest teams. Both are shown side by side before
  anything is saved.
- **What if this team got someone else?** The system works out who else would have to move and what it
  costs, with as little disruption as makes sense. The coordinator can then make exactly those
  changes. If anything has changed since, it asks again instead of guessing.
- **Where are places missing?** For each supervisor, what would improve if they could take one more
  team, and for whom.

Teams whose supervisor has accepted are never moved.

![Two ways to match compared, and the supervisors whose extra place would help most](docs/img/compare.png)

<img src="docs/img/what-if.png" width="420" alt="Giving team 7 another supervisor would also move team 14">

*Both pictures show the demo class with one place per supervisor.*

![The coordinator's overview with team status and supervisor workload](docs/img/overview.png)

Two decisions worth knowing about:

- **The algorithm is not trusted.** Before saving, the Java service re-checks every result: each
  student in exactly one team, nobody over capacity, no declined pair, no supervisor on their own
  team's panel. PostgreSQL constraints
  back this up, and the tests feed in wrong answers to prove they are refused.
- **Summaries can be wrong, so they are checked.** Any number in a summary that is not in the
  report is flagged. If the summary service is down, the report is still saved.

![Teams with their shared interests, supervisor and the reason for the match](docs/img/coordinator.png)

More detail, including what was tried and dropped, is in [docs/how-it-works.md](docs/how-it-works.md).

![A report summary with the source of each sentence](docs/img/summary.png)

## Results

Measured on a **synthetic class** of 60 invented students and 15 invented supervisors in 12 topics,
written for this project. It is small and hand-made, so read these numbers as a check that the parts
work, not as a forecast for a real university. In 24 of the 60 profiles the interest is paraphrased
without the field's usual terms ("stopping people from stealing passwords").

**Is the closest supervisor from the right field?**

| | Usual vocabulary (36) | Paraphrased (24) |
| --- | --- | --- |
| Keywords (TF-IDF) | 94% | 0% |
| **Embeddings (MiniLM)** | **100%** | **75%** |

**Do teammates share a topic?** Share of teammate pairs with the same hidden topic, mean of 10 seeds
(random: 200 draws). Five students per topic and teams of four make 80% the best possible.

| | Same topic | Skill variety |
| --- | --- | --- |
| Random teams | 7% | 79% |
| Keywords (TF-IDF) | 12% | 72% |
| Embeddings, interests only | 64% | 78% |
| **Embeddings, some weight on skills (default)** | **65%** | **84%** |
| Embeddings, more weight on skills | 59% | 92% |

**Does assigning all teams at once help?** With room for one team per supervisor, the average
similarity is 0.53, against 0.47 when teams choose in turn. 90% of teams get a supervisor from a
member's field, against 83%.

**What does protecting weak matches cost?** Same setting, mean of 10 seeds. A match is weak below 0.25.

| | Average | Weakest team | Weak matches (of 15) | Supervisor from a member's field |
| --- | --- | --- | --- | --- |
| One team at a time | 0.47 | 0.03 | 3.2 | 83% |
| **Best overall fit (default)** | **0.53** | 0.09 | 1.9 | **90%** |
| Protect weak matches | 0.52 | **0.14** | **1.7** | 87% |

It is a trade, and a small one: the weakest team gains, but it usually still has a weak match, and
slightly fewer teams get someone from their field. With the demo's normal number of places the two
ways are almost the same. That is why it is a choice and not the default. Its strength was picked on
this same synthetic class.

Reproduce with `cd nlp-service && uv run python ../eval/run_eval.py`. The quality of the summaries
has not been measured. In the few reports tried, DistilBART mostly copied whole sentences and left
out the project's aim.

## Run it

You need Docker. The images take about 3 GB of disk, and the first run downloads the two models
(about 540 MB).

```sh
docker compose up --build
```

Open <http://localhost:8080> and sign in as `coordinator@example.edu` with `demo-password`. The demo
people are invented and all share that password. `python3 scripts/smoke.py --selection-only` starts a
round in which students are choosing, and `--keep-open` plays one up to the first report. Both print a
student and a supervisor to sign in as. The API is documented at
<http://localhost:8080/swagger-ui.html>.

Most of the size is PyTorch, which only DistilBART needs. Without it, summaries are made of sentences
picked from the report, and everything else works the same:

```sh
NLP_EXTRAS= docker compose up --build
```

To run it without demo data, set `PROFILE=default`, `COORDINATOR_EMAIL`, `COORDINATOR_PASSWORD` and
`DATABASE_PASSWORD`. Put it behind HTTPS, since sign-in uses HTTP Basic. Behind such a proxy also set
`SERVER_FORWARD_HEADERS_STRATEGY=native` for `core-service`, so that wrong passwords are counted for each
visitor and not for the proxy. After 10 wrong passwords for one account, or 100 in all, an address has to
wait up to five minutes. People can change the password they were given under "Password".

## Tests

```sh
cd nlp-service && uv run pytest     # includes property tests against brute-force optimal solutions
cd core-service && mvn verify       # real PostgreSQL through Testcontainers, needs Docker
cd frontend && npm ci && npm test   # the pages, against a stand-in for the API
python3 scripts/smoke.py            # a whole round against the running stack
```

## Limits

- Not tried with real students or supervisors, and embeddings can carry social bias. That is one
  reason why everything is a proposal that a person confirms.
- English only: the embedding model was trained mostly on English text.
- A student who finds a supervisor alone takes a whole place. If many do, fewer places are left, and
  the remaining teams get weaker matches or none until a coordinator adds places.
- "What if" needs a place for every team that has no supervisor. When places run short, the bottleneck
  list says where to add one.
- Nobody is notified by email. Requests and answers are shown after signing in.
- Expertise suggested from titles is rough, above all for people with many different works. It is
  there to be edited.
- Grouping compares every pair of students, and is limited to 500 students per round.
- The "weak match" warning uses a cut-off picked by looking at the demo data.

## License

[MIT](LICENSE)
