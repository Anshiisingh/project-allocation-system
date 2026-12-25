import { useState } from "react";
import { get, post } from "./api";
import { Field, TextField, useAction } from "./ui";

interface Found { titles: string[]; expertise: string[] }

/** Suggests expertise from publication titles. Nothing is saved: the text goes into the form to edit. */
export function ExpertiseHelper({ orcid, setOrcid, suggest }: {
  orcid: string;
  setOrcid: (value: string) => void;
  suggest: (expertise: string) => void;
}) {
  const [titles, setTitles] = useState("");
  const [note, setNote] = useState("");
  const { busy, run } = useAction();
  const look = (ask: () => Promise<Found>) => run(async () => {
    const found = await ask();
    if (found.expertise.length) suggest(found.expertise.join(", "));
    setNote(found.titles.length
      ? `Suggested from ${found.titles.length} titles. Please check and edit it.`
      : "No titles were found.");
  });
  return (
    <>
      <Field label="ORCID iD (optional)" name="orcid" value={orcid} placeholder="0000-0002-1825-0097"
        pattern="\d{4}-\d{4}-\d{4}-\d{3}[\dX]" autoComplete="off" onChange={(e) => setOrcid(e.target.value)} />
      <p><button type="button" className="plain" disabled={busy || !orcid}
        onClick={() => look(() => get(`/faculty/expertise?orcid=${encodeURIComponent(orcid.trim())}`))}>
        {busy ? "Reading titles…" : "Suggest expertise from ORCID"}</button></p>
      <details>
        <summary>Or paste titles from Google Scholar, Scopus or a CV</summary>
        <TextField label="Publication titles, one on each line" value={titles} onChange={(e) => setTitles(e.target.value)} />
        <p><button type="button" className="plain" disabled={busy || !titles.trim()}
          onClick={() => look(() => post("/faculty/expertise",
            { titles: titles.split("\n").map((t) => t.trim().slice(0, 500)).filter(Boolean).slice(0, 300) }))}>
          Suggest expertise from these</button></p>
      </details>
      <p className="muted small" role="status">{note}</p>
    </>
  );
}
