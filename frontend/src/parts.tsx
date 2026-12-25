import { download, post } from "./api";
import type { Overview, Report, Status, Team, Workload } from "./types";
import { ActionButton, Badge, Card, WithReason, when } from "./ui";

export const STEPS: Record<Status, string> = {
  DRAFT: "Students enrolled",
  SELECTING: "Students choosing",
  GROUPED: "Teams formed",
  MATCHED: "Supervisors proposed",
  ACTIVE: "Projects running",
  CLOSED: "Finished",
};

export function Steps({ status }: { status: Status }) {
  const at = Object.keys(STEPS).indexOf(status);
  return (
    <ol className="steps">
      {Object.values(STEPS).map((label, i) => (
        <li key={label} className={i < at ? "past" : i === at ? "now" : ""} aria-current={i === at ? "step" : undefined}>
          {label}
        </li>
      ))}
    </ol>
  );
}

export function Members({ team }: { team: Team }) {
  return (
    <ul className="members">
      {team.members.map((m) => (
        <li key={m.id}>
          <strong>{m.name}</strong>
          {!team.selfChosen && <div>{m.idea ?? m.interests}</div>}
          <div className="muted small">{m.skills.join(", ")}</div>
        </li>
      ))}
    </ul>
  );
}

export function Topic({ team }: { team: Team }) {
  return team.topicTitle && <div><strong>{team.topicTitle}</strong><p className="prose">{team.topicAbstract}</p></div>;
}

export function Marks({ team }: { team: Team }) {
  if (team.evaluations.length === 0) return null;
  const given = team.evaluations.flatMap((e) => (e.mark === null ? [] : [e.mark]));
  return (
    <div className="part">
      <strong>Evaluation panel</strong>
      {team.evaluations.map((e) => (
        <p key={e.id} className="small">
          {e.facultyName}{e.matchedArea && `, on “${e.matchedArea}”`}
          {e.mark === null ? ": no mark yet" : `: ${e.mark}/100. ${e.comment}`}
        </p>
      ))}
      {given.length > 1 && <p>Average {(given.reduce((a, b) => a + b, 0) / given.length).toFixed(1)}/100</p>}
    </div>
  );
}

// --- charts

/** Each bar is one supervisor: the track is what they can take, the fill what they have. */
export function WorkloadChart({ people }: { people: Workload[] }) {
  const most = Math.max(1, ...people.map((p) => Math.max(p.capacity, p.teams)));
  return (
    <ul className="workload">
      {people.map((p) => (
        <li key={p.facultyId} title={`${p.name}: ${p.teams} of ${p.capacity} places taken`}>
          <span>{p.name}</span>
          <span className="lane" aria-hidden="true">
            <span className="track" style={{ width: `${(100 * p.capacity) / most}%` }} />
            <span className="fill" style={{ width: `${(100 * p.teams) / most}%` }} />
          </span>
          <span className="num">{p.teams} of {p.capacity}{p.teams > p.capacity && " (over)"}</span>
        </li>
      ))}
    </ul>
  );
}

export function TeamStatusChart({ of }: { of: Overview }) {
  const parts = [
    { label: "Supervisor accepted", value: of.accepted, tone: "done" },
    { label: "Waiting for an answer", value: of.proposed, tone: "part-way" },
    { label: "No supervisor yet", value: of.withoutSupervisor, tone: "open" },
  ];
  if (of.teams === 0) return <p className="muted">There are no teams in an open round.</p>;
  return (
    <>
      <div className="segments" aria-hidden="true">
        {parts.filter((p) => p.value > 0).map((p) => (
          <span key={p.label} className={p.tone} style={{ flexGrow: p.value }} title={`${p.label}: ${p.value}`} />
        ))}
      </div>
      <ul className="legend">
        {parts.map((p) => (
          <li key={p.label}><span className={"swatch " + p.tone} /> {p.label} <strong className="num">{p.value}</strong></li>
        ))}
      </ul>
    </>
  );
}

// --- reports

export const STAGES = { PROPOSAL: "Proposal", MIDTERM: "Mid-term report", FINAL: "Final report" };

function Summary({ report, changed }: { report: Report; changed: () => void }) {
  if (report.summaryStatus === "PENDING") return <p className="muted">The summary is being written.</p>;
  if (report.summaryStatus === "FAILED") {
    return (
      <p>The summary could not be written.{" "}
        <ActionButton plain task={() => post(`/reports/${report.id}/summary`).then(changed)}>Try again</ActionButton></p>
    );
  }
  return (
    <>
      <p className="prose">{report.summary}</p>
      <p className="muted small">
        {report.summaryMethod === "abstractive"
          ? `Written by a model (${report.summaryModel}). Check it against the report.`
          : `Sentences picked from the report (${report.summaryModel}).`}
      </p>
      {report.summarySentences.filter((s) => s.unsupportedNumbers).map((s) => (
        <p key={s.sentence} className="warn">
          Check this: “{s.sentence}” mentions {s.unsupportedNumbers}, which is not in the report.
        </p>
      ))}
      <details>
        <summary>Where each sentence comes from</summary>
        <div className="scroll">
          <table>
            <thead><tr><th>Summary</th><th>Closest sentence in the report</th><th className="num">Similarity</th></tr></thead>
            <tbody>
              {report.summarySentences.map((s, i) => (
                <tr key={i}><td>{s.sentence}</td><td>{s.source}</td><td className="num">{s.support.toFixed(2)}</td></tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </>
  );
}

export function ReportCard({ report, canReview, changed }: { report: Report; canReview: boolean; changed: () => void }) {
  const review = (body: object) => post(`/reports/${report.id}/review`, body).then(changed);
  const { fileName } = report;
  return (
    <Card title={STAGES[report.stage]} aside={
      report.review === "APPROVED" ? <Badge tone="good">Approved</Badge>
        : report.review === "PENDING" ? <Badge tone="wait">Waiting for review</Badge>
          : <Badge tone="bad">Changes requested</Badge>}>
      <p className="muted small">Submitted {when(report.submittedAt)}</p>
      {report.reviewComment && <p>Supervisor: {report.reviewComment}</p>}
      <h3>Summary</h3>
      <Summary report={report} changed={changed} />
      <details><summary>Full report</summary><p className="prose">{report.content}</p></details>
      {fileName && (
        <p><ActionButton plain busyLabel="Downloading…" task={() => download(`/reports/${report.id}/file`, fileName)}>
          Download {fileName}</ActionButton></p>
      )}
      {canReview && report.review === "PENDING" && (
        <div className="row">
          <ActionButton task={() => review({ approved: true })} done="Report approved.">Approve</ActionButton>
          <WithReason label="Ask for changes" question="What should the team change?"
            submit={(comment) => review({ approved: false, comment })} />
        </div>
      )}
    </Card>
  );
}

