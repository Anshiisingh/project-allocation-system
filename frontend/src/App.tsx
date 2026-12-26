import { type ReactNode, useCallback, useEffect, useState } from "react";
import { HashRouter, Link, NavLink, Navigate, Route, Routes, useLocation } from "react-router";
import * as api from "./api";
import { CoordinatorHome, People, RoundPage, Rounds } from "./pages/coordinator";
import { FacultyHome, FacultyProfile, FacultyRequests, FacultyTeams } from "./pages/faculty";
import { StudentHome, StudentReports } from "./pages/student";
import type { Me, MyWork, Role } from "./types";
import { Card, Field, Form, Notice, Page } from "./ui";

export function App() {
  const [me, setMe] = useState<Me | null>(null);
  const [message, setMessage] = useState({ text: "", isError: false });
  const say = useCallback((text: string, isError = false) => setMessage({ text, isError }), []);
  const signOut = () => { api.signOut(); say(""); setMe(null); };
  const note = message.text && <p role={message.isError ? "alert" : "status"} className={"notice" + (message.isError ? " bad" : "")}>{message.text}</p>;
  return (
    <Notice value={say}>
      <HashRouter>{me
        ? <Shell me={me} signOut={signOut} note={note} clear={say}>{PAGES[me.role]}</Shell>
        : <SignIn done={setMe} note={note} />}</HashRouter>
    </Notice>
  );
}

function SignIn({ done, note }: { done: (me: Me) => void; note: ReactNode }) {
  return (
    <main className="narrow">
      <h1>Project allocation</h1>
      {note}
      <Card title="Sign in">
        <Form label="Sign in" busyLabel="Signing in…" submit={async (v) => done(await api.signIn(v.email!, v.password!))}>
          <Field label="Email" name="email" type="email" required autoComplete="username" />
          <Field label="Password" name="password" type="password" required autoComplete="current-password" />
        </Form>
      </Card>
      <ThemeButton />
    </main>
  );
}

const MENU: Record<Role, [path: string, label: string][]> = {
  COORDINATOR: [["/", "Overview"], ["/rounds", "Rounds"], ["/people", "People"]],
  FACULTY: [["/", "Overview"], ["/requests", "Requests"], ["/teams", "My teams"], ["/profile", "Profile"]],
  STUDENT: [["/", "My project"], ["/reports", "Reports"]],
};

// Which pages exist per role is only convenience. The service checks every request itself.
const PAGES: Record<Role, (refresh: () => void) => ReactNode> = {
  COORDINATOR: () => <>
    <Route path="/" element={<CoordinatorHome />} />
    <Route path="/rounds" element={<Rounds />} />
    <Route path="/rounds/:id" element={<RoundPage />} />
    <Route path="/people" element={<People />} /></>,
  FACULTY: (refresh) => <>
    <Route path="/" element={<FacultyHome />} />
    <Route path="/requests" element={<FacultyRequests changed={refresh} />} />
    <Route path="/teams" element={<FacultyTeams />} />
    <Route path="/profile" element={<FacultyProfile />} /></>,
  STUDENT: () => <>
    <Route path="/" element={<StudentHome />} />
    <Route path="/reports" element={<StudentReports />} /></>,
};

function Shell({ me, signOut, note, clear, children }: {
  me: Me;
  signOut: () => void;
  note: ReactNode;
  clear: (text: string) => void;
  children: (refresh: () => void) => ReactNode;
}) {
  const { pathname } = useLocation();
  const [waiting, setWaiting] = useState(0);
  const count = useCallback(() => {
    if (me.role === "FACULTY") {
      // Only a number in the menu, so a failure here is not worth a message.
      api.get<MyWork>("/dashboard/my-work").then((w) => setWaiting(w.pendingRequests), () => {});
    }
  }, [me.role]);
  useEffect(() => { clear(""); count(); }, [pathname, clear, count]);
  return (
    <div className="shell">
      <header>
        <Link to="/" className="brand">Project allocation</Link>
        <nav aria-label="Main">
          {MENU[me.role].map(([path, label]) => (
            <NavLink key={path} to={path} end={path === "/"}>
              {label}{path === "/requests" && waiting > 0 && <span className="count">{waiting}<span className="hidden"> waiting</span></span>}
            </NavLink>
          ))}
        </nav>
        <div className="who">
          <span>{me.email}<br /><span className="muted small">{me.role === "FACULTY" ? "Supervisor" : me.role === "STUDENT" ? "Student" : "Coordinator"}</span></span>
          <div className="row"><ThemeButton /><Link to="/password">Password</Link><button type="button" className="plain" onClick={signOut}>Sign out</button></div>
        </div>
      </header>
      <main>
        {note}
        <Routes>{children(count)}<Route path="/password" element={<Password email={me.email} />} /><Route path="*" element={<Navigate to="/" replace />} /></Routes>
      </main>
    </div>
  );
}

function Password({ email }: { email: string }) {
  return (
    <Page title="Change password">
      <Card>
        <Form label="Change password" done="Password changed." reset submit={async (v) => {
          if (v.next !== v.again) throw new Error("The two new passwords are not the same");
          await api.changePassword(email, v.current!, v.next!);
        }}>
          <Field label="Current password" name="current" type="password" required autoComplete="current-password" />
          <Field label="New password" name="next" type="password" required minLength={10} maxLength={72} autoComplete="new-password" hint="At least 10 characters." />
          <Field label="New password again" name="again" type="password" required autoComplete="new-password" />
        </Form>
      </Card>
    </Page>
  );
}

const systemIsDark = () => window.matchMedia?.("(prefers-color-scheme: dark)").matches ?? false;

function ThemeButton() {
  const [dark, setDark] = useState(() => (localStorage.getItem("theme") ?? (systemIsDark() ? "dark" : "light")) === "dark");
  useEffect(() => { document.documentElement.style.colorScheme = dark ? "dark" : "light"; }, [dark]);
  const change = () => { localStorage.setItem("theme", dark ? "light" : "dark"); setDark(!dark); };
  return <button type="button" className="plain" onClick={change}>{dark ? "Light mode" : "Dark mode"}</button>;
}
