import { useEffect, useState } from "react";
import { Link } from "react-router";
import { get, post, put } from "../api";
import { ExpertiseHelper } from "../ExpertiseHelper";
import { Members, ReportCard, Steps, Topic, WorkloadChart } from "../parts";
import type { Faculty, IncomingRequest, MyWork, Report, Round, RoundDetail, Team } from "../types";
import {
  ActionButton, Badge, Card, Field, Figure, Form, Loaded, Page, TextField, WithReason, useData, when,
} from "../ui";

export function FacultyHome() {
  const work = useData(() => get<MyWork>("/dashboard/my-work"));
  return (
    <Page title="Overview">
      <Loaded from={work}>{(w) => (
        <>
          <div className="figures">
            <Figure label="Teams now" value={`${w.teams} of ${w.capacity}`} />
            <Figure label="Requests waiting" value={w.pendingRequests} />
            <Figure label="Completed projects" value={w.completedProjects} />
          </div>
          <Card title="My workload">
            <WorkloadChart people={[{ facultyId: 0, name: "Places taken", teams: w.teams, capacity: w.capacity }]} />
            <p className="muted small">Teams that are proposed to you count as well, until you decline them.
              You can change how many you take in <Link to="/profile">your profile</Link>.</p>
          </Card>
          {w.pendingRequests > 0 && <p><Link to="/requests">Answer the waiting requests</Link></p>}
        </>
      )}</Loaded>
    </Page>
  );
}

export function FacultyRequests({ changed }: { changed: () => void }) {
  const requests = useData(() => get<IncomingRequest[]>("/requests"));
  const after = () => { requests.reload(); changed(); };
  return (
    <Page title="Student requests">
      <Loaded from={requests}>{(list) => list.length === 0
        ? <Card><p>No requests are waiting for you.</p></Card>
        : list.map((r) => (
          <Card key={r.id} title={r.title} aside={<span className="muted small">{when(r.at)}</span>}>
            <p>{r.studentName} · <a href={"mailto:" + r.studentEmail}>{r.studentEmail}</a></p>
            <p className="muted small">{r.roundName} · {r.skills.join(", ")}</p>
            <p className="prose">{r.description}</p>
            <div className="row">
              <ActionButton done={`${r.studentName} was told that you agree.`}
                task={() => post(`/requests/${r.id}/approve`).then(after)}>Approve</ActionButton>
              <WithReason label="Decline" question="Why? The student will see this."
                submit={(reason) => post(`/requests/${r.id}/reject`, { reason }).then(after)} />
            </div>
          </Card>
        ))}</Loaded>
    </Page>
  );
}

type WithReports = Team & { reports: Report[] };

async function loadTeams() {
  const rounds = await get<Round[]>("/rounds");
  return Promise.all(rounds.map(async (r) => {
    const { round, teams } = await get<RoundDetail>(`/rounds/${r.id}`);
    return {
      round, teams: await Promise.all(teams.map(async (t): Promise<WithReports> => (
        { ...t, reports: await get<Report[]>(`/teams/${t.id}/reports`) }))),
    };
  }));
}

export function FacultyTeams() {
  const rounds = useData(loadTeams);
  const waiting = rounds.data?.some((r) => r.teams.some((t) => t.reports.some((x) => x.summaryStatus === "PENDING")));
  useEffect(() => {
    if (!waiting) return;
    const timer = setInterval(rounds.reload, 3000);
    return () => clearInterval(timer);
  }, [waiting, rounds.reload]);
  return (
    <Page title="My teams">
      <Loaded from={rounds}>{(list) => list.length === 0
        ? <Card><p>Teams appear here when you approve a request, or when you are proposed as a supervisor.</p></Card>
        : list.map(({ round, teams }) => {
          const all = teams.map((t) => <OneTeam key={t.id} round={round} team={t} changed={rounds.reload} />);
          return round.status === "CLOSED" ? (
            <details key={round.id} className="stack"><summary>{round.name} (finished)</summary>{all}</details>
          ) : (
            <div key={round.id} className="stack"><Card title={round.name}><Steps status={round.status} /></Card>{all}</div>
          );
        })}</Loaded>
    </Page>
  );
}

function OneTeam({ round, team, changed }: { round: Round; team: WithReports; changed: () => void }) {
  const mine = team.evaluations.find((e) => e.mine); // set only for a panel member
  const s = team.supervision;
  const proposed = !mine && s?.status === "PROPOSED";
  const finished = team.reports.some((r) => r.stage === "FINAL" && r.review === "APPROVED");
  return (
    <>
      <Card title={"Team " + team.number} aside={
        mine ? <Badge tone="none">You are on the evaluation panel</Badge>
          : proposed ? <Badge tone="wait">You are proposed as supervisor</Badge>
            : <Badge tone="good">You are the supervisor</Badge>}>
        <Topic team={team} />
        <Members team={team} />
        {mine && mine.mark !== null && <p>Your mark: {mine.mark}/100. {mine.comment}</p>}
        {mine && !finished && <p className="muted">You can give a mark once the final report is approved.</p>}
        {mine && finished && round.status === "ACTIVE" && (
          <Form label="Save mark" done="Mark saved."
            submit={(v) => post(`/evaluations/${mine.id}`, { mark: Number(v.mark), comment: v.comment }).then(changed)}>
            <Field label="Mark (0 to 100)" name="mark" type="number" min={0} max={100} required defaultValue={mine.mark ?? ""} />
            <TextField label="Comment for the team" name="comment" required maxLength={2000} defaultValue={mine.comment ?? ""} />
          </Form>
        )}
        {proposed && (
          <div className="row">
            <ActionButton done="You accepted the team." task={() => post(`/supervisions/${s.id}/accept`).then(changed)}>Accept</ActionButton>
            <WithReason label="Decline" question="Why? The coordinator will see this."
              submit={(reason) => post(`/supervisions/${s.id}/decline`, { reason }).then(changed)} />
          </div>
        )}
      </Card>
      {team.reports.toReversed().map((r) => (
        <ReportCard key={r.id} report={r} canReview={!mine && round.status === "ACTIVE"} changed={changed} />
      ))}
    </>
  );
}

export function FacultyProfile() {
  const profile = useData(() => get<Faculty>("/profile"));
  return (
    <Page title="My profile">
      <Loaded from={profile}>{(me) => (
        <Card><FacultyForm of={me} save={(body) => put("/profile", body).then(profile.reload)} /></Card>
      )}</Loaded>
    </Page>
  );
}

/** Used by supervisors for themselves and by coordinators for anyone. */
export function FacultyForm({ of, save }: { of: Faculty; save: (body: object) => Promise<unknown> }) {
  const [expertise, setExpertise] = useState(of.expertise);
  const [orcid, setOrcid] = useState(of.orcid ?? "");
  return (
    <Form label="Save profile" done="Profile saved." submit={(v) => save({
      name: v.name, department: v.department, expertise, capacity: Number(v.capacity),
      orcid: orcid || null, scopusId: v.scopusId || null,
    })}>
      <Field label="Name" name="name" required maxLength={200} defaultValue={of.name} />
      <Field label="Email" value={of.email} readOnly hint="Also the sign-in name, so it cannot be changed here." />
      <Field label="Department" name="department" required maxLength={200} defaultValue={of.department} />
      <Field label="How many teams at most" name="capacity" type="number" min={0} max={100} required defaultValue={of.capacity} />
      <TextField label="Expertise, separated by commas" name="expertise" required maxLength={4000} value={expertise}
        onChange={(e) => setExpertise(e.target.value)} />
      <ExpertiseHelper orcid={orcid} setOrcid={setOrcid} suggest={setExpertise} />
      <Field label="Scopus author ID (optional)" name="scopusId" pattern="\d{5,15}" defaultValue={of.scopusId ?? ""}
        hint="Only kept for reference. Scopus needs a paid key, so nothing is read from it." />
    </Form>
  );
}
