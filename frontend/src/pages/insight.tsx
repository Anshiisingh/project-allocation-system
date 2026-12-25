import { useState } from "react";
import { get, post } from "../api";
import type { Bottlenecks, Faculty, MatchOption, Move, Round, Team, WhatIf } from "../types";
import { ActionButton, Badge, Card, Field, Form, Select } from "../ui";

// Questions a coordinator can ask about the matching before agreeing to it.

const signed = (n: number) => (n < 0 ? "−" : "+") + Math.abs(n).toFixed(2);

function Moves({ of, before = "Now" }: { of: Move[]; before?: string }) {
  return (
    <div className="scroll"><table>
      <thead><tr><th>Team</th><th>{before}</th><th>Would be</th></tr></thead>
      <tbody>{of.map((m) => (
        <tr key={m.teamId}><td className="num">{m.teamNumber}</td>
          <td>{m.fromName ?? "Nobody"}{m.fromScore !== null && ` (${m.fromScore.toFixed(2)})`}</td>
          <td>{m.toName} ({m.toScore.toFixed(2)}){m.matchedArea && `, on “${m.matchedArea}”`}</td></tr>
      ))}</tbody>
    </table></div>
  );
}

export function CompareOptions({ round, changed }: { round: Round; changed: () => void }) {
  const [options, setOptions] = useState<MatchOption[]>();
  const [best, fair] = options ?? [];
  const same = best && fair && best.average === fair.average && best.weakest === fair.weakest;
  return (
    <Card title="Two ways to match">
      <p className="muted">The best overall fit can leave one team with a poor match. Protecting weak matches gives up some
        of the overall fit to help those teams. Compare them first; nothing is saved until you choose.</p>
      {options && (
        <div className="scroll"><table>
          <thead><tr><th>Way</th><th className="num">Average fit</th><th className="num">Weakest team</th><th className="num">Weak matches</th><th><span className="hidden">Choose</span></th></tr></thead>
          <tbody>{options.map((o) => (
            <tr key={String(o.protectWeak)}><td>{o.protectWeak ? "Protect weak matches" : "Best overall fit"}</td>
              <td className="num">{o.average.toFixed(3)}</td><td className="num">{o.weakest.toFixed(2)}</td><td className="num">{o.weakMatches} of {o.teams}</td>
              <td className="num"><ActionButton plain busyLabel="Matching…"
                task={() => post(`/rounds/${round.id}/match`, { protectWeak: o.protectWeak }).then(changed)}>Use this</ActionButton></td></tr>
          ))}</tbody>
        </table></div>
      )}
      {same && <p>Both give the same result here, so there is nothing to trade.</p>}
      {!options && <ActionButton plain busyLabel="Comparing…"
        task={async () => setOptions(await get<MatchOption[]>(`/rounds/${round.id}/match-options`))}>Compare</ActionButton>}
    </Card>
  );
}

export function BottleneckCard({ round }: { round: Round }) {
  const [found, setFound] = useState<Bottlenecks>();
  return (
    <Card title="Where one more place would help">
      <p className="muted">For each supervisor, how much better the best matching would be if they could take one more team. Teams whose supervisor
        accepted, or was chosen by a person, stay where they are.</p>
      {found && found.withoutPlace > 0 && <p className="warn">{found.withoutPlace} {found.withoutPlace === 1 ? "team" : "teams"} cannot get a supervisor with the places there are now.</p>}
      {found?.bottlenecks.length === 0 && <p>One more place would not improve any team.</p>}
      {found?.bottlenecks.map((b) => (
        <details key={b.facultyId}>
          <summary>{b.name}, now {b.capacity} {b.capacity === 1 ? "place" : "places"}: {b.placed > 0 && "one more team gets a supervisor, "}
            total fit {signed(b.gain)}</summary>
          <Moves of={b.moves} before="Best with the present places" />
        </details>
      ))}
      <p><ActionButton plain busyLabel="Looking…"
        task={async () => setFound(await get<Bottlenecks>(`/rounds/${round.id}/bottlenecks`))}>{found ? "Look again" : "Find out"}</ActionButton></p>
    </Card>
  );
}

export function WhatIfForm({ team, faculty, changed }: { team: Team; faculty: Faculty[]; changed: () => void }) {
  const [answer, setAnswer] = useState<WhatIf & { facultyId: number }>();
  const others = answer?.moves.filter((m) => m.teamId !== team.id).length ?? 0;
  return (
    <details>
      <summary>What if this team got someone else?</summary>
      <Form label="Show what would change" busyLabel="Working it out…" submit={async (v) => {
        setAnswer(undefined);
        const found = await get<WhatIf>(`/teams/${team.id}/what-if?facultyId=${v.facultyId}`);
        setAnswer({ ...found, facultyId: Number(v.facultyId) });
      }}>
        <Select label="Supervisor to try" name="facultyId" onChange={() => setAnswer(undefined)}>
          {faculty.filter((f) => f.id !== team.supervision?.facultyId).map((f) => <option key={f.id} value={f.id}>{f.name}: {f.expertise}</option>)}
        </Select>
      </Form>
      {answer && (
        <div className="part">
          <div className="row spread">
            <strong>{others === 0 ? "No other team would move" : `${others} other ${others === 1 ? "team" : "teams"} would move`}</strong>
            {/* A sum means nothing if one of the teams had no score before. */}
            {answer.moves.every((m) => m.fromScore !== null)
              && <Badge tone={answer.change < -0.005 ? "wait" : "none"}>Total fit {signed(answer.change)}</Badge>}
          </div>
          <Moves of={answer.moves} />
          <Form label="Make these changes" submit={(v) => post(`/teams/${team.id}/what-if`, {
            facultyId: answer.facultyId, reason: v.reason,
            moves: answer.moves.map((m) => ({ teamId: m.teamId, facultyId: m.toFacultyId })),
          }).then(() => { setAnswer(undefined); changed(); })} done="Changes made.">
            <Field label="Reason" name="reason" required maxLength={500} />
          </Form>
        </div>
      )}
    </details>
  );
}
