import {
  type ChangeEvent, type ComponentProps, type FormEvent, type ReactNode, createContext, use, useCallback,
  useEffect, useId, useState,
} from "react";

// --- messages

type Say = (text: string, isError?: boolean) => void;
export const Notice = createContext<Say>(() => {});

const messageOf = (error: unknown) => (error instanceof Error ? error.message : "Something went wrong");

// --- loading

/** Loads data for a page. `reload` fetches it again without clearing what is on the screen. */
export function useData<T>(load: () => Promise<T>, key: unknown = null) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState("");
  const [turn, setTurn] = useState(0);
  useEffect(() => {
    let current = true; // an answer that arrives after a newer question is dropped
    load().then(
      (value) => { if (current) { setData(value); setError(""); } },
      (problem) => { if (current) setError(messageOf(problem)); },
    );
    return () => { current = false; };
    // `load` is a new function on every render. `key` says when the question really changed.
  }, [key, turn]);
  const reload = useCallback(() => setTurn((n) => n + 1), []);
  return { data, error, reload };
}

export function Loaded<T>({ from, children }: {
  from: { data: T | null; error: string };
  children: (data: T) => ReactNode;
}) {
  if (from.error) return <p role="alert" className="bad">{from.error}</p>;
  if (from.data === null) return <p className="muted">Loading…</p>;
  return children(from.data);
}

// --- actions

/** Runs something that can fail, one at a time. Errors are shown, never swallowed. */
export function useAction() {
  const say = use(Notice);
  const [busy, setBusy] = useState(false);
  const run = async (task: () => Promise<unknown>, done = "") => {
    setBusy(true);
    try {
      await task();
      say(done);
      return true;
    } catch (error) {
      say(messageOf(error), true);
      return false;
    } finally {
      setBusy(false);
    }
  };
  return { busy, run };
}

export function ActionButton({ task, done, busyLabel = "Working…", plain, children }: {
  task: () => Promise<unknown>;
  done?: string;
  busyLabel?: string;
  plain?: boolean;
  children: ReactNode;
}) {
  const { busy, run } = useAction();
  return (
    <button type="button" className={plain ? "plain" : ""} disabled={busy} onClick={() => run(task, done)}>
      {busy ? busyLabel : children}
    </button>
  );
}

type Values = Record<string, string>;

export function Form({ submit, done, label, busyLabel = "Saving…", reset, children }: {
  submit: (values: Values) => Promise<unknown>;
  done?: string;
  label: string;
  busyLabel?: string;
  reset?: boolean;
  children: ReactNode;
}) {
  const { busy, run } = useAction();
  const onSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = event.currentTarget;
    const values = Object.fromEntries(new FormData(form)) as Values;
    if ((await run(() => submit(values), done)) && reset) form.reset();
  };
  return (
    <form onSubmit={onSubmit}>
      {children}
      <p><button type="submit" disabled={busy}>{busy ? busyLabel : label}</button></p>
    </form>
  );
}

export function Field({ label, hint, ...input }: { label: string; hint?: string } & ComponentProps<"input">) {
  const id = useId();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <input id={id} aria-describedby={hint && id + "h"} {...input} />
      {hint && <p id={id + "h"} className="muted small">{hint}</p>}
    </div>
  );
}

export function TextField({ label, ...area }: { label: string } & ComponentProps<"textarea">) {
  const id = useId();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <textarea id={id} {...area} />
    </div>
  );
}

export function Select({ label, children, ...select }: { label: string } & ComponentProps<"select">) {
  const id = useId();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <select id={id} {...select}>{children}</select>
    </div>
  );
}

/** A button that asks for a reason first, because the other side will want to know. */
export function WithReason({ label, question, submit, done }: {
  label: string;
  question: string;
  submit: (reason: string) => Promise<unknown>;
  done?: string;
}) {
  const [open, setOpen] = useState(false);
  if (!open) return <button type="button" className="plain" onClick={() => setOpen(true)}>{label}</button>;
  return (
    <div className="reason">
      <Form label={label} submit={(v) => submit(v.reason!)} done={done}>
        <Field label={question} name="reason" required maxLength={500} autoFocus />
      </Form>
      <button type="button" className="plain" onClick={() => setOpen(false)}>Cancel</button>
    </div>
  );
}

// --- layout

export function Card({ title, aside, children }: { title?: ReactNode; aside?: ReactNode; children: ReactNode }) {
  return (
    <section className="card">
      {(title || aside) && <div className="row spread">{title && <h2>{title}</h2>}{aside}</div>}
      {children}
    </section>
  );
}

export function Page({ title, aside, children }: { title: string; aside?: ReactNode; children: ReactNode }) {
  useEffect(() => { document.title = `${title} · Project allocation`; }, [title]);
  return (
    <div className="stack">
      <div className="row spread"><h1>{title}</h1>{aside}</div>
      {children}
    </div>
  );
}

export function Figure({ label, value }: { label: string; value: ReactNode }) {
  return <div className="card figure"><span className="muted">{label}</span><strong>{value}</strong></div>;
}

type Tone = "good" | "wait" | "bad" | "none";
export function Badge({ tone, children }: { tone: Tone; children: ReactNode }) {
  return <span className={"badge " + tone}>{children}</span>;
}

export function Filter({ value, onChange }: { value: string; onChange: (text: string) => void }) {
  return (
    <input type="search" className="filter" aria-label="Filter by any text" placeholder="Filter…" value={value}
      onChange={(event: ChangeEvent<HTMLInputElement>) => onChange(event.target.value)} />
  );
}

export const matches = (text: string, ...values: (string | null)[]) =>
  values.some((v) => v?.toLowerCase().includes(text.trim().toLowerCase()));

export const when = (iso: string) =>
  new Date(iso).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });
