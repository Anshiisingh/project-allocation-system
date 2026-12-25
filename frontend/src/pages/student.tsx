import { type DragEvent, useEffect, useState } from "react";
import { get, post, put } from "../api";
import { Marks, Members, ReportCard, STAGES, Steps, Topic } from "../parts";
import type { MySelection, Recommendation, Report, RequestStatus, Round, RoundDetail, Team } from "../types";
import {
  ActionButton, Badge, Card, Field, Form, Loaded, Page, TextField, useAction, useData, when,
} from "../ui";

interface Mine { round: Round; team: Team | null; selection: MySelection; reports: Report[] }

async function loadMine(): Promise<Mine[]> {
  const rounds = await get<Round[]>("/rounds");
  return Promise.all(rounds.map(async (round) => {
    const [detail, selection] = await Promise.all([
      get<RoundDetail>(`/rounds/${round.id}`), get<MySelection>(`/rounds/${round.id}/my-selection`)]);
    const team = detail.teams[0] ?? null;
    const reports = team ? await get<Report[]>(`/teams/${team.id}/reports`) : [];
    return { round: detail.round, team, selection, reports };
  }));
}

export function StudentHome() {
  const mine = useData(loadMine);
  return (
    <Page title="My project">
      <Loaded from={mine}>{(rounds) => rounds.length === 0
        ? <Card><p>You will see your project here once the coordinator adds you to a round.</p></Card>
        : rounds.map((m) => (
          <div key={m.round.id} className="stack">
            <Card title={m.round.name} aside={<Term round={m.round} />}><Steps status={m.round.status} /></Card>
            {m.team ? <MyTeam round={m.round} team={m.team} changed={mine.reload} />
              : m.round.status === "SELECTING" ? <Choosing {...m} changed={mine.reload} />
                : <Card><p>Teams have not been formed yet.</p></Card>}
          </div>
        ))}</Loaded>
    </Page>
  );
}

function Term({ round }: { round: Round }) {
  return <span className="muted">{[round.academicYear, round.semester].filter(Boolean).join(", ")}</span>;
}

// --- before the deadline: an idea, and someone to supervise it

const REQUEST: Record<RequestStatus, { tone: "good" | "wait" | "bad" | "none"; label: string }> = {
  PENDING: { tone: "wait", label: "Waiting for an answer" },
  APPROVED: { tone: "good", label: "Approved" },
  REJECTED: { tone: "bad", label: "Declined" },
  WITHDRAWN: { tone: "none", label: "Withdrawn" },
  EXPIRED: { tone: "none", label: "Not answered in time" },
};

function Choosing({ round, selection, changed }: Mine & { changed: () => void }) {
  const over = Date.parse(round.selectionDeadline!) <= Date.now();
  const pending = selection.requests.find((r) => r.status === "PENDING");
  if (over) return <Card title="The deadline has passed"><p>Everyone without a supervisor is being placed in a team. Please look again in a minute.</p></Card>;
  return (
    <>
      <Card title="Find a supervisor yourself" aside={<Badge tone="wait">Until {when(round.selectionDeadline!)}</Badge>}>
        <p>Describe your idea, look at who fits it, and ask one person at a time. If nobody has agreed by the
          deadline, you are placed in a team with similar ideas and get a supervisor automatically.</p>
      </Card>
      {selection.requests.length > 0 && (
        <Card title="My requests">
          <ul className="members">
            {selection.requests.map((r) => (
              <li key={r.id} className="row spread">
                <div><strong>{r.facultyName}</strong> <span className="muted small">{when(r.at)}</span>
                  {r.reason && <div className="small">“{r.reason}”</div>}</div>
                <div className="row"><Badge tone={REQUEST[r.status].tone}>{REQUEST[r.status].label}</Badge>
                  {r.status === "PENDING" && <ActionButton plain done="Request withdrawn."
                    task={() => post(`/requests/${r.id}/withdraw`).then(changed)}>Withdraw</ActionButton>}</div>
              </li>
            ))}
          </ul>
        </Card>
      )}
      <Card title="My project idea">
        {pending ? (
          <><strong>{selection.title}</strong><p className="prose">{selection.description}</p>
            <p className="muted small">To change it, withdraw your request first.</p></>
        ) : (
          <Form label={selection.title ? "Save changes" : "Save idea"} done="Idea saved."
            submit={(v) => put(`/rounds/${round.id}/idea`, v).then(changed)}>
            <Field label="Title" name="title" required maxLength={200} defaultValue={selection.title ?? ""} />
            <TextField label="What do you want to build?" name="description" required maxLength={4000}
              defaultValue={selection.description ?? ""} />
          </Form>
        )}
      </Card>
      {selection.title && !pending && (
        <Recommendations key={selection.title + selection.description} round={round} changed={changed} />
      )}
    </>
  );
}

function Recommendations({ round, changed }: { round: Round; changed: () => void }) {
  const [found, setFound] = useState<Recommendation[] | null>(null);
  return (
    <Card title="Supervisors who fit this idea">
      <p className="muted">Compared by meaning, not by shared words. Only people with free places are shown.</p>
      <ActionButton plain={found !== null} busyLabel="Comparing…"
        task={async () => setFound(await get(`/rounds/${round.id}/recommendations`))}>
        {found ? "Look again" : "Show the 5 closest"}</ActionButton>
      {found?.length === 0 && <p>Nobody has a free place at the moment.</p>}
      <ol className="ranked">
        {found?.map((r) => (
          <li key={r.facultyId}>
            <div className="grow">
              <strong>{r.name}</strong> <span className="muted">{r.department}</span>
              <div className="small">{r.expertise}</div>
              <div className="muted small">Similarity {r.score.toFixed(2)}, closest on “{r.matchedArea}” · {r.freePlaces} free {r.freePlaces === 1 ? "place" : "places"}</div>
            </div>
            <ActionButton busyLabel="Sending…" done={`Request sent to ${r.name}.`}
              task={() => post(`/rounds/${round.id}/requests`, { facultyId: r.facultyId }).then(changed)}>
              Send request</ActionButton>
          </li>
        ))}
      </ol>
    </Card>
  );
}

// --- once there is a team

function MyTeam({ round, team, changed }: { round: Round; team: Team; changed: () => void }) {
  const s = team.supervision;
  return (
    <>
      <Card title={team.selfChosen ? "Your project" : "Your team"} aside={
        s ? <Badge tone={s.status === "ACCEPTED" ? "good" : "wait"}>{s.status === "ACCEPTED" ? "Supervisor confirmed" : "Supervisor not confirmed yet"}</Badge>
          : <Badge tone="none">No supervisor yet</Badge>}>
        <Topic team={team} />
        <Members team={team} />
        {s && <p>Supervisor: <strong>{s.facultyName}</strong></p>}
        <Marks team={team} />
      </Card>
      {!s && (round.status === "GROUPED" || round.status === "MATCHED") && (
        <Card title={team.topicTitle ? "Change your topic" : "Propose a topic"}>
          <p className="muted">Supervisors are matched on this. Without it, your team’s own ideas and interests are used.</p>
          <Form label="Save topic" done="Topic saved." submit={(v) => put(`/teams/${team.id}/topic`, v).then(changed)}>
            <Field label="Title" name="title" required maxLength={200} defaultValue={team.topicTitle ?? ""} />
            <TextField label="What do you want to build?" name="description" required maxLength={4000}
              defaultValue={team.topicAbstract ?? ""} />
          </Form>
        </Card>
      )}
    </>
  );
}

export function StudentReports() {
  const mine = useData(loadMine);
  const waiting = mine.data?.some((m) => m.reports.some((r) => r.summaryStatus === "PENDING"));
  // Summaries are written in the background, so look again while one is missing.
  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(mine.reload, 3000);
    return () => clearInterval(timer);
  }, [waiting, mine.reload]);
  return (
    <Page title="Reports">
      <Loaded from={mine}>{(rounds) => {
        const started = rounds.filter((m) => m.team && (m.round.status === "ACTIVE" || m.round.status === "CLOSED"));
        if (started.length === 0) return <Card><p>You can submit reports once the projects have started.</p></Card>;
        return started.map((m) => {
          const next = Object.values(STAGES)[m.reports.filter((r) => r.review === "APPROVED").length];
          return (
            <div key={m.round.id} className="stack">
              <h2>{m.round.name}</h2>
              {m.round.status === "ACTIVE" && next && m.reports.at(-1)?.review !== "PENDING"
                && <SubmitReport team={m.team!} stage={next} changed={mine.reload} />}
              {m.reports.toReversed().map((r) => <ReportCard key={r.id} report={r} canReview={false} changed={mine.reload} />)}
            </div>
          );
        });
      }}</Loaded>
    </Page>
  );
}

function SubmitReport({ team, stage, changed }: { team: Team; stage: string; changed: () => void }) {
  const [file, setFile] = useState<File | null>(null);
  const [over, setOver] = useState(false);
  const { busy, run } = useAction();
  const upload = () => run(async () => {
    const form = new FormData();
    form.append("file", file!);
    await post(`/teams/${team.id}/reports/file`, form);
    changed();
  }, "Report submitted.");
  const drop = (event: DragEvent) => {
    event.preventDefault();
    setOver(false);
    setFile(event.dataTransfer.files[0] ?? null);
  };
  return (
    <Card title={"Submit: " + stage}>
      <label className={"drop" + (over ? " over" : "")} onDrop={drop} onDragLeave={() => setOver(false)}
        onDragOver={(e) => { e.preventDefault(); setOver(true); }}>
        <strong>{file ? file.name : "Choose a file, or drop it here"}</strong>
        <span className="muted small">PDF or Word (.docx), up to 10 MB</span>
        <input type="file" accept=".pdf,.docx" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
      </label>
      <p><button type="button" disabled={!file || busy} onClick={upload}>{busy ? "Uploading…" : "Submit file"}</button></p>
      <details>
        <summary>Paste the text instead</summary>
        <Form label="Submit text" done="Report submitted."
          submit={(v) => post(`/teams/${team.id}/reports`, v).then(changed)}>
          <TextField label="Report text" name="content" required minLength={50} maxLength={200000} />
        </Form>
      </details>
    </Card>
  );
}
