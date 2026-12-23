# Project Allocation and Faculty Mapping

**Forms student project teams, matches each team to a supervisor by meaning rather than keywords,
and summarises their reports, with a person in charge of every decision.**

![Teams with their shared interests, supervisor and the reason for the match](docs/img/coordinator.png)

Allocating final-year projects by hand is slow, and it is hard to see whether the result is any
good. This system takes a class from enrolment to final report: it proposes teams and supervisors,
explains each proposal, lets supervisors decline and coordinators override, forms evaluation panels,
and keeps a history.

## About this repository

This is a **from-scratch rebuild, written in December 2026**, of a university project described in:

> S. Goel, A. Singh, K. Singla and S. Jhingran, "Smart System for Project Allocation and Mapping with
> Faculty Recommendation and Transformer-Based Report Summarization: A Proposed Approach," *2026 2nd
> International Conference on Cognitive Computing in Engineering, Communications, Sciences and
> Biomedical Health Informatics (IC3ECSBHI)*, 2026, pp. 340–345.
> [doi:10.1109/IC3ECSBHI67834.2026.11468873](https://doi.org/10.1109/IC3ECSBHI67834.2026.11468873)

The original was a team project, in which I worked mostly on the AI/ML part.

This rebuild covers the four modules named in the paper's abstract: faculty recommendation, student
grouping, evaluation panels and abstractive report summaries. The paper also uses Google Scholar and
institutional records. I read only ORCID here, because Google Scholar has no public API, and
I have no access to a university's records. An
[earlier prototype](https://github.com/SankalpGoel/smart_system_for_project_allocation_and_mapping)
by Sankalp Goel is public; no code from it is used here. The design choices and every number below
belong to this rebuild and are **not** results from the paper.

## How it works

```mermaid
flowchart LR
    UI[Web page] --> Core
    subgraph Core[core-service: Spring Boot]
      R[Round life cycle] --> V[Checks every proposal]
    end
    Core --> DB[(PostgreSQL)]
    Core --> NLP
    subgraph NLP[nlp-service: FastAPI]
      E[MiniLM sentence embeddings] --> G[Team grouping]
      E --> M[Supervisors and panels]
      B[DistilBART] --> S[Report summaries]
      E --> S
    end
```

| Step | What happens |
| --- | --- |
| **Group** | Interests become sentence embeddings. A balanced k-means, whose assignment step is solved exactly, keeps team sizes even. Swaps then trade a little shared interest for more varied skills. |
| **Match** | Teams and supervisors are compared by meaning. All teams are assigned at once with the Hungarian algorithm, within each supervisor's capacity. |
| **Decide** | Supervisors accept or decline. A decline is remembered, and only the open teams are matched again. Coordinators can swap students or choose a supervisor, with a reason. |
| **Report** | Proposal, mid-term and final reports, each approved before the next. Every report is summarised in the background, and each summary sentence is shown next to the report sentence it is closest to. |
| **Evaluate** | Each team gets a panel of people who know the field but do not supervise the team, with the work spread evenly. Panel members mark the final report without seeing each other's marks. |

A supervisor's expertise can be typed in, or suggested from the titles on their public ORCID record.

Two decisions worth knowing about:

- **The algorithm is not trusted.** Before saving, the Java service re-checks every result: each
  student in exactly one team, nobody over capacity, no declined pair, no supervisor on their own
  team's panel. PostgreSQL constraints
  back this up, and the tests feed in wrong answers to prove they are refused.
- **Summaries can be wrong, so they are checked.** Any number in a summary that is not in the
  report is flagged. If the summary service is down, the report is still saved.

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
people are invented and all share that password. `python3 scripts/smoke.py --keep-open` plays a round
up to the first report and prints a student and a supervisor to sign in as. The API is documented at
<http://localhost:8080/swagger-ui.html>.

Most of the size is PyTorch, which only DistilBART needs. Without it, summaries are made of sentences
picked from the report, and everything else works the same:

```sh
NLP_EXTRAS= docker compose up --build
```

To run it without demo data, set `PROFILE=default`, `COORDINATOR_EMAIL`, `COORDINATOR_PASSWORD` and
`DATABASE_PASSWORD`. Put it behind HTTPS, since sign-in uses HTTP Basic.

## Tests

```sh
cd nlp-service && uv run pytest     # includes property tests against brute-force optimal solutions
cd core-service && mvn verify       # real PostgreSQL through Testcontainers, needs Docker
python3 scripts/smoke.py            # a whole round against the running stack
```

## Limits

- Not tried with real students or supervisors, and embeddings can carry social bias. That is one
  reason why everything is a proposal that a person confirms.
- English only: the embedding model was trained mostly on English text.
- Expertise suggested from ORCID titles is rough, above all for people with many different works. It is
  there to be edited.
- Grouping compares every pair of students, and is limited to 500 students per round.
- The "weak match" warning uses a cut-off picked by looking at the demo data.

## License

[MIT](LICENSE)
