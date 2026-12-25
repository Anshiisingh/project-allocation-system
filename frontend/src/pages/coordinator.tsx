import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { get, post, put } from "../api";
import { ExpertiseHelper } from "../ExpertiseHelper";
import { Marks, Members, STEPS, Steps, TeamStatusChart, Topic, WorkloadChart } from "../parts";
import type {
  Faculty, Overview, Participant, Progress, Round, RoundDetail, Student, Team, Workload,
} from "../types";
import {
  ActionButton, Badge, Card, Field, Figure, Filter, Form, Loaded, Page, Select, TextField, matches, useData, when,
} from "../ui";
import { FacultyForm } from "./faculty";
import { BottleneckCard, CompareOptions, WhatIfForm } from "./insight";

export function CoordinatorHome() {
  const overview = useData(() => get<Overview>("/dashboard/overview"));
  return (
    <Page title="Overview">
      <Loaded from={overview}>{(o) => (
        <>
          <div className="figures">
            <Figure label="Students" value={o.students} />
            <Figure label="Supervisors" value={o.faculty} />
            <Figure label="Teams in open rounds" value={o.teams} />
            <Figure label="Requests waiting" value={o.pendingRequests} />
          </div>
          <Card title="Teams and their supervisors"><TeamStatusChart of={o} /></Card>
          <Card title="Supervisor workload">
            <p className="muted small">Places taken in all open rounds, out of what each person can take.</p>
            <WorkloadChart people={o.workload} />
          </Card>
        </>
      )}</Loaded>
    </Page>
  );
}

// --- rounds

export function Rounds() {
  const rounds = useData(() => get<Round[]>("/rounds"));
  const navigate = useNavigate();
  return (
    <Page title="Rounds">
      <Loaded from={rounds}>{(list) => list.map((r) => (
        <Card key={r.id} title={<Link to={`/rounds/${r.id}`}>{r.name}</Link>} aside={<span className="muted">{STEPS[r.status]}</span>}>
          <p className="muted small">{[r.academicYear, r.semester, `${r.students} students`].filter(Boolean).join(" · ")}</p>
        </Card>
      ))}</Loaded>
      <Card title="New round">
        <p className="muted">Every registered student is enrolled.</p>
        <Form label="Create round" submit={async (v) => {
          const created = await post<RoundDetail>("/rounds", {
            name: v.name, teamSize: Number(v.teamSize), skillWeight: Number(v.skillWeight),
            academicYear: v.academicYear || null, semester: v.semester || null,
            protectWeak: v.protectWeak === "yes",
          });
          navigate(`/rounds/${created.round.id}`);
        }}>
          <Field label="Name" name="name" required maxLength={120} />
          <div className="columns">
            <Field label="Academic year" name="academicYear" maxLength={20} placeholder="2026-27" />
            <Field label="Semester" name="semester" maxLength={40} placeholder="Odd" />
            <Field label="Largest team size" name="teamSize" type="number" min={2} max={10} defaultValue={4} required />
            <Field label="Weight on varied skills" name="skillWeight" type="number" min={0} max={2} step={0.05}
              defaultValue={0.15} required hint="0 looks at shared interests only." />
            <Select label="When good supervisors run out" name="protectWeak">
              <option value="no">Aim for the best overall fit</option>
              <option value="yes">Protect the weakest matches</option>
            </Select>
          </div>
        </Form>
      </Card>
    </Page>
  );
}

export function RoundPage() {
  const { id } = useParams();
  const page = useData(async () => {
    const [detail, participants, faculty] = await Promise.all([
      get<RoundDetail>(`/rounds/${id}`), get<Participant[]>(`/rounds/${id}/participants`), get<Faculty[]>("/faculty")]);
    return { detail, participants, faculty };
  }, id);
  return (
    <Page title={page.data?.detail.round.name ?? "Round"} aside={<Link to="/rounds">All rounds</Link>}>
      <Loaded from={page}>{({ detail, participants, faculty }) => (
        <RoundBody detail={detail} participants={participants} faculty={faculty} changed={page.reload} />
      )}</Loaded>
    </Page>
  );
}

function RoundBody({ detail: { round, teams, events }, participants, faculty, changed }: {
  detail: RoundDetail;
  participants: Participant[];
  faculty: Faculty[];
  changed: () => void;
}) {
  const act = (path: string) => () => post(`/rounds/${round.id}/${path}`).then(changed);
  const unmatched = teams.filter((t) => !t.supervision).length;
  const accepted = teams.filter((t) => t.supervision?.status === "ACCEPTED").length;
  const marked = teams.some((t) => t.evaluations.some((e) => e.mark !== null));
  return (
    <>
      <Card>
        <Steps status={round.status} />
        <div className="row">
          {round.status === "DRAFT" && <ActionButton plain busyLabel="Forming teams…" task={act("group")}>Form teams now</ActionButton>}
          {round.status === "SELECTING" && <ActionButton busyLabel="Placing students…" task={act("selection/end")}>End now and place everyone else</ActionButton>}
          {round.status === "GROUPED" && <>
            <ActionButton busyLabel="Matching…" task={act("match")}>Propose supervisors</ActionButton>
            <ActionButton plain busyLabel="Forming teams…" task={act("group")}>Form teams again</ActionButton></>}
          {round.status === "MATCHED" && unmatched > 0 && <ActionButton busyLabel="Matching…" task={act("match")}>Match {unmatched} remaining</ActionButton>}
          {round.status === "MATCHED" && accepted === teams.length && <ActionButton task={act("activate")}>Start projects</ActionButton>}
          {round.status === "ACTIVE" && <ActionButton task={act("close")}>Close round</ActionButton>}
          <span className="muted">{teams.length ? `${teams.length} teams, ${accepted} with an accepted supervisor` : `${round.students} students enrolled`}</span>
        </div>
      </Card>
      {(round.status === "DRAFT" || round.status === "SELECTING") && <DeadlineCard round={round} changed={changed} />}
      <Participants list={participants} open={round.status === "SELECTING"} />
      {round.status === "GROUPED" && <CompareOptions round={round} changed={changed} />}
      {(round.status === "GROUPED" || round.status === "MATCHED") && <BottleneckCard round={round} />}
      {round.status === "GROUPED" && <SwapForm round={round} teams={teams} changed={changed} />}
      {round.status === "ACTIVE" && !marked && <PanelForm round={round} teams={teams} changed={changed} />}
      <div className="teams">{teams.map((t) => <TeamCard key={t.id} round={round} team={t} faculty={faculty} changed={changed} />)}</div>
      <details className="card">
        <summary>History</summary>
        <div className="scroll"><table><tbody>
          {events.map((e, i) => <tr key={i}><td>{when(e.at)}</td><td>{e.action}</td><td>{e.detail}</td><td>{e.actor}</td></tr>)}
        </tbody></table></div>
      </details>
    </>
  );
}

function DeadlineCard({ round, changed }: { round: Round; changed: () => void }) {
  return (
    <Card title="Let students choose first" aside={round.selectionDeadline && <Badge tone="wait">Until {when(round.selectionDeadline)}</Badge>}>
      <p className="muted">Until the deadline, students describe an idea, see the five closest supervisors and ask one of them.
        Afterwards, everyone without a supervisor is grouped and matched automatically.</p>
      <Form label={round.selectionDeadline ? "Move the deadline" : "Open the selection"} done="Deadline saved."
        submit={(v) => put(`/rounds/${round.id}/selection`, { deadline: new Date(v.deadline!).toISOString() }).then(changed)}>
        <Field label="Deadline, in your local time" name="deadline" type="datetime-local" required />
      </Form>
    </Card>
  );
}

const PROGRESS: Record<Progress, { tone: "good" | "wait" | "none"; label: string }> = {
  NOTHING_YET: { tone: "none", label: "Nothing yet" },
  IDEA: { tone: "none", label: "Has an idea" },
  REQUESTED: { tone: "wait", label: "Asked" },
  IN_TEAM: { tone: "none", label: "In a team" },
  SUPERVISOR_PROPOSED: { tone: "wait", label: "Proposed" },
  ASSIGNED: { tone: "good", label: "Assigned" },
};

function Participants({ list, open }: { list: Participant[]; open: boolean }) {
  const [text, setText] = useState("");
  const shown = list.filter((p) => matches(text, p.name, p.email, p.ideaTitle, p.facultyName, PROGRESS[p.progress].label));
  return (
    <details className="card" open={open}>
      <summary>Students and their progress ({list.length})</summary>
      <Filter value={text} onChange={setText} />
      <div className="scroll tall"><table>
        <thead><tr><th>Student</th><th>Project idea</th><th>Status</th><th>Supervisor</th></tr></thead>
        <tbody>{shown.map((p) => (
          <tr key={p.studentId}><td>{p.name}<div className="muted">{p.email}</div></td><td>{p.ideaTitle ?? "–"}</td>
            <td><Badge tone={PROGRESS[p.progress].tone}>{PROGRESS[p.progress].label}</Badge></td><td>{p.facultyName ?? "–"}</td></tr>
        ))}</tbody>
      </table></div>
    </details>
  );
}

function SwapForm({ round, teams, changed }: { round: Round; teams: Team[]; changed: () => void }) {
  const options = teams.filter((t) => !t.selfChosen).map((t) => (
    <optgroup key={t.id} label={"Team " + t.number}>{t.members.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}</optgroup>
  ));
  return (
    <details className="card">
      <summary>Swap two students</summary>
      <Form label="Swap" submit={(v) => post(`/rounds/${round.id}/swap`,
        { firstStudentId: Number(v.a), secondStudentId: Number(v.b) }).then(changed)}>
        <div className="columns"><Select label="First student" name="a">{options}</Select>
          <Select label="Second student" name="b">{options}</Select></div>
      </Form>
    </details>
  );
}

function PanelForm({ round, teams, changed }: { round: Round; teams: Team[]; changed: () => void }) {
  const formed = teams.some((t) => t.evaluations.length > 0);
  return (
    <details className="card" open={!formed}>
      <summary>{formed ? "Form the evaluation panels again" : "Form evaluation panels"}</summary>
      <p className="muted">Each final report is marked by people who know the field but do not supervise the team.</p>
      <Form label="Form panels" busyLabel="Forming panels…"
        submit={(v) => post(`/rounds/${round.id}/panels`, { size: Number(v.size) }).then(changed)}>
        <Field label="Evaluators per team" name="size" type="number" min={1} max={5} defaultValue={2} required />
      </Form>
    </details>
  );
}

// Below this, a match in the demo data was usually off topic. A prompt to look, not a verdict.
const WEAK_MATCH = 0.25;

function TeamCard({ round, team, faculty, changed }: { round: Round; team: Team; faculty: Faculty[]; changed: () => void }) {
  const s = team.supervision;
  return (
    <Card title={"Team " + team.number} aside={team.selfChosen && <Badge tone="none">Found their own supervisor</Badge>}>
      {team.keywords.length > 0 && <p className="muted">{team.keywords.join(" · ")}</p>}
      <Topic team={team} />
      <Members team={team} />
      {!team.selfChosen && <p className="muted small">{team.cohesion === null ? "Changed by hand"
        : `Shared interest ${team.cohesion.toFixed(2)} · skill variety ${Math.round(team.skillDiversity! * 100)}%`}</p>}
      {s && (
        <div className="part">
          <div className="row spread"><strong>{s.facultyName}</strong>
            <Badge tone={s.status === "ACCEPTED" ? "good" : "wait"}>{s.status === "ACCEPTED" ? "Accepted" : "Waiting for answer"}</Badge></div>
          {s.source === "MANUAL" && <p className="small muted">Chosen by the coordinator</p>}
          {s.source === "REQUESTED" && <p className="small muted">Asked by the student</p>}
          {s.score !== null && <p className="small">{s.rank === 1 ? "Closest match" : `Match number ${s.rank}`} ({s.score.toFixed(2)}), on “{s.matchedArea}”</p>}
          {s.score !== null && s.score < WEAK_MATCH && <p className="small warn">Weak match. Worth checking by hand.</p>}
          {s.candidates.length > 0 && (
            <details><summary>Closest supervisors</summary><table><tbody>
              {s.candidates.map((c) => <tr key={c.facultyId}><td>{c.name}</td><td>{c.matchedArea}</td><td className="num">{c.score.toFixed(2)}</td></tr>)}
            </tbody></table></details>
          )}
        </div>
      )}
      <Marks team={team} />
      {team.refusals.map((r, i) => <p key={i} className="small warn">{r.facultyName} declined: {r.reason}</p>)}
      {round.status === "MATCHED" && s?.status !== "ACCEPTED" && <WhatIfForm team={team} faculty={faculty} changed={changed} />}
      {(round.status === "GROUPED" || round.status === "MATCHED") && (
        <details>
          <summary>Choose a supervisor by hand</summary>
          <Form label="Assign" submit={(v) => put(`/teams/${team.id}/supervisor`,
            { facultyId: Number(v.facultyId), reason: v.reason }).then(changed)}>
            <Select label="Supervisor" name="facultyId">{faculty.map((f) => <option key={f.id} value={f.id}>{f.name}: {f.expertise}</option>)}</Select>
            <Field label="Reason" name="reason" required maxLength={500} />
          </Form>
        </details>
      )}
    </Card>
  );
}

// --- people

export function People() {
  const [tab, setTab] = useState<"students" | "faculty">("students");
  const [text, setText] = useState("");
  const people = useData(async () => {
    const [students, faculty, overview] = await Promise.all([
      get<Student[]>("/students"), get<Faculty[]>("/faculty"), get<Overview>("/dashboard/overview")]);
    return { students, faculty, workload: overview.workload };
  });
  return (
    <Page title="People">
      <Loaded from={people}>{({ students, faculty, workload }) => (
        <>
          <div className="row spread">
            <div className="row">
              <button type="button" className={tab === "students" ? "" : "plain"} aria-pressed={tab === "students"} onClick={() => setTab("students")}>Students ({students.length})</button>
              <button type="button" className={tab === "faculty" ? "" : "plain"} aria-pressed={tab === "faculty"} onClick={() => setTab("faculty")}>Supervisors ({faculty.length})</button>
            </div>
            <Filter value={text} onChange={setText} />
          </div>
          {tab === "students"
            ? <Students list={students.filter((s) => matches(text, s.name, s.email, s.interests, s.skills.join(" ")))} changed={people.reload} />
            : <Supervisors list={faculty.filter((f) => matches(text, f.name, f.email, f.department, f.expertise))} workload={workload} changed={people.reload} />}
        </>
      )}</Loaded>
    </Page>
  );
}

const skillsOf = (text: string) => [...new Set(text.split(",").map((s) => s.trim()).filter(Boolean))];
const Password = () => <Field label="First password" name="password" type="password" minLength={8} maxLength={72} required autoComplete="new-password" />;

function Students({ list, changed }: { list: Student[]; changed: () => void }) {
  const [editing, setEditing] = useState<number | null>(null);
  return (
    <>
      <details className="card">
        <summary>Add a student</summary>
        <Form label="Add student" done="Student added." reset submit={(v) => post("/students", {
          name: v.name, email: v.email, interests: v.interests, skills: skillsOf(v.skills!), password: v.password,
        }).then(changed)}>
          <Field label="Name" name="name" required maxLength={200} />
          <Field label="Email" name="email" type="email" required />
          <TextField label="Interests" name="interests" required maxLength={4000} />
          <Field label="Skills, separated by commas" name="skills" />
          <Password />
        </Form>
      </details>
      <div className="card scroll"><table>
        <thead><tr><th>Name</th><th>Interests</th><th>Skills</th><th><span className="hidden">Edit</span></th></tr></thead>
        <tbody>{list.map((s) => editing === s.id ? (
          <tr key={s.id}><td colSpan={4}>
            <Form label="Save" done="Student saved." submit={async (v) => {
              await put(`/students/${s.id}`, { name: v.name, interests: v.interests, skills: skillsOf(v.skills!) });
              setEditing(null);
              changed();
            }}>
              <Field label="Name" name="name" required maxLength={200} defaultValue={s.name} />
              <TextField label="Interests" name="interests" required maxLength={4000} defaultValue={s.interests} />
              <Field label="Skills, separated by commas" name="skills" defaultValue={s.skills.join(", ")} />
            </Form>
            <button type="button" className="plain" onClick={() => setEditing(null)}>Cancel</button>
          </td></tr>
        ) : (
          <tr key={s.id}><td>{s.name}<div className="muted">{s.email}</div></td><td>{s.interests}</td><td>{s.skills.join(", ")}</td>
            <td className="num"><button type="button" className="plain" aria-label={"Edit " + s.name} onClick={() => setEditing(s.id)}>Edit</button></td></tr>
        ))}</tbody>
      </table></div>
    </>
  );
}

function Supervisors({ list, workload, changed }: { list: Faculty[]; workload: Workload[]; changed: () => void }) {
  const [editing, setEditing] = useState<number | null>(null);
  const load = new Map(workload.map((w) => [w.facultyId, w.teams]));
  return (
    <>
      <AddSupervisor changed={changed} />
      <div className="card scroll"><table>
        <thead><tr><th>Name</th><th>Department</th><th>Expertise</th><th className="num">Teams</th><th><span className="hidden">Edit</span></th></tr></thead>
        <tbody>{list.map((f) => editing === f.id ? (
          <tr key={f.id}><td colSpan={5}>
            <FacultyForm of={f} save={async (body) => { await put(`/faculty/${f.id}`, body); setEditing(null); changed(); }} />
            <button type="button" className="plain" onClick={() => setEditing(null)}>Cancel</button>
          </td></tr>
        ) : (
          <tr key={f.id}><td>{f.name}<div className="muted">{f.email}</div></td><td>{f.department}</td><td>{f.expertise}</td>
            <td className="num">{load.get(f.id) ?? 0} of {f.capacity}</td>
            <td className="num"><button type="button" className="plain" aria-label={"Edit " + f.name} onClick={() => setEditing(f.id)}>Edit</button></td></tr>
        ))}</tbody>
      </table></div>
    </>
  );
}

function AddSupervisor({ changed }: { changed: () => void }) {
  const [expertise, setExpertise] = useState("");
  const [orcid, setOrcid] = useState("");
  return (
    <details className="card">
      <summary>Add a supervisor</summary>
      <Form label="Add supervisor" done="Supervisor added." reset submit={async (v) => {
        const { id, ...added } = await post<Faculty>("/faculty", {
          name: v.name, email: v.email, department: v.department, expertise,
          capacity: Number(v.capacity), password: v.password,
        });
        if (orcid) await put(`/faculty/${id}`, { ...added, email: undefined, orcid });
        setExpertise("");
        setOrcid("");
        changed();
      }}>
        <Field label="Name" name="name" required maxLength={200} />
        <Field label="Email" name="email" type="email" required />
        <Field label="Department" name="department" required maxLength={200} />
        <TextField label="Expertise, separated by commas" name="expertise" required maxLength={4000} value={expertise}
          onChange={(e) => setExpertise(e.target.value)} />
        <ExpertiseHelper orcid={orcid} setOrcid={setOrcid} suggest={setExpertise} />
        <Field label="How many teams at most" name="capacity" type="number" min={0} max={100} defaultValue={2} required />
        <Password />
      </Form>
    </details>
  );
}
