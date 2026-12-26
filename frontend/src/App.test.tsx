import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { App } from "./App";

// Plays the part of core-service. Each test fills in the answers it needs.
let answers: Record<string, (body: unknown) => unknown>;
let sent: string[];
let authorization: string | undefined;

beforeEach(() => {
  answers = {};
  sent = [];
  window.location.hash = "";
  vi.stubGlobal("fetch", async (url: string, init: RequestInit) => {
    const call = `${init.method} ${url.replace("/api", "")}`;
    sent.push(call);
    authorization = (init.headers as Record<string, string>).Authorization;
    const answer = answers[call];
    if (!answer) return Response.json({ detail: "No answer for " + call }, { status: 404 });
    const value = answer(typeof init.body === "string" ? JSON.parse(init.body) : init.body);
    return value instanceof Response ? value : Response.json(value);
  });
});
afterEach(cleanup);

async function signIn(role: string) {
  answers["GET /me"] = () => ({ email: "me@test.edu", role });
  render(<App />);
  await userEvent.type(screen.getByLabelText("Email"), "me@test.edu");
  await userEvent.type(screen.getByLabelText("Password"), "password");
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
}

const round = {
  id: 1, name: "Autumn", status: "SELECTING", teamSize: 4, skillWeight: 0.15, academicYear: null, semester: null,
  protectWeak: false,
  selectionDeadline: new Date(Date.now() + 86_400_000).toISOString(), students: 4,
};

test("a wrong password is explained", async () => {
  await signIn("STUDENT");
  cleanup();
  render(<App />);
  answers["GET /me"] = () => new Response(null, { status: 401 });
  await userEvent.type(screen.getByLabelText("Email"), "me@test.edu");
  await userEvent.type(screen.getByLabelText("Password"), "wrong");
  await userEvent.click(screen.getByRole("button", { name: "Sign in" }));
  expect((await screen.findByRole("alert")).textContent).toBe("Wrong email or password");
});

test("a student saves an idea, sees who fits, and asks one of them", async () => {
  const selection = { title: null as string | null, description: null as string | null, requests: [] as object[] };
  answers["GET /rounds"] = () => [round];
  answers["GET /rounds/1"] = () => ({ round, teams: [], events: [] });
  answers["GET /rounds/1/my-selection"] = () => ({ ...selection });
  answers["PUT /rounds/1/idea"] = (body) => { Object.assign(selection, body); return null; };
  answers["GET /rounds/1/recommendations"] = () => [{
    facultyId: 7, name: "Dr. Rao", department: "CSE", expertise: "soil, water", score: 0.61, matchedArea: "soil", freePlaces: 1,
  }];
  answers["POST /rounds/1/requests"] = (body) => {
    expect(body).toEqual({ facultyId: 7 });
    selection.requests = [{ id: 3, facultyName: "Dr. Rao", status: "PENDING", reason: null, at: new Date().toISOString() }];
    return null;
  };

  await signIn("STUDENT");
  await userEvent.type(await screen.findByLabelText("Title"), "Soil sensor");
  await userEvent.type(screen.getByLabelText("What do you want to build?"), "Cheap probes");
  await userEvent.click(screen.getByRole("button", { name: "Save idea" }));
  await userEvent.click(await screen.findByRole("button", { name: "Show the 5 closest" }));
  await userEvent.click(await screen.findByRole("button", { name: "Send request" }));

  expect(await screen.findByText("Waiting for an answer")).toBeTruthy();
  // One request at a time: nobody else can be asked, and the idea is fixed.
  expect(screen.queryByRole("button", { name: "Send request" })).toBeNull();
  expect(screen.queryByLabelText("Title")).toBeNull();
});

test("a supervisor must give a reason to decline, and the counter follows", async () => {
  let open = true;
  answers["GET /dashboard/my-work"] = () => ({ teams: 1, capacity: 3, pendingRequests: open ? 1 : 0, completedProjects: 2 });
  answers["GET /requests"] = () => open ? [{
    id: 3, roundName: "Autumn", studentName: "Asha", studentEmail: "asha@test.edu", skills: ["java"],
    title: "Soil sensor", description: "<b>Cheap</b> probes", at: new Date().toISOString(),
  }] : [];
  answers["POST /requests/3/reject"] = (body) => { expect(body).toEqual({ reason: "On leave" }); open = false; return null; };

  await signIn("FACULTY");
  expect(await screen.findByText("1 of 3", { selector: "strong" })).toBeTruthy();
  const menu = within(screen.getByRole("navigation"));
  await userEvent.click(menu.getByRole("link", { name: /Requests/ }));
  expect(await screen.findByText("<b>Cheap</b> probes")).toBeTruthy(); // shown as text, never as markup

  await userEvent.click(screen.getByRole("button", { name: "Decline" }));
  await userEvent.click(screen.getByRole("button", { name: "Decline" }));
  expect(sent).not.toContain("POST /requests/3/reject"); // the browser asks for the reason
  await userEvent.type(screen.getByLabelText("Why? The student will see this."), "On leave");
  await userEvent.click(screen.getByRole("button", { name: "Decline" }));
  expect(await screen.findByText("No requests are waiting for you.")).toBeTruthy();
  expect(menu.queryByText(/waiting/)).toBeNull();
});

test("a coordinator sees who else would move before giving a team someone else", async () => {
  const supervision = {
    id: 5, facultyId: 1, facultyName: "Dr. Rao", status: "PROPOSED", source: "MATCHED", score: 0.6, rank: 1,
    matchedArea: "soil", candidates: [],
  };
  const team = {
    id: 11, number: 1, keywords: [], cohesion: null, skillDiversity: null, topicTitle: null, topicAbstract: null,
    selfChosen: false, members: [], supervision, refusals: [], evaluations: [],
  };
  const person = { department: "CSE", capacity: 1, orcid: null, scopusId: null };
  answers["GET /rounds"] = () => [round];
  answers["GET /rounds/1"] = () => ({ round: { ...round, status: "MATCHED" }, teams: [team], events: [] });
  answers["GET /rounds/1/participants"] = () => [];
  answers["GET /faculty"] = () => [
    { ...person, id: 1, name: "Dr. Rao", email: "a@test.edu", expertise: "soil" },
    { ...person, id: 2, name: "Dr. Sen", email: "b@test.edu", expertise: "water" }];
  answers["GET /teams/11/what-if?facultyId=2"] = () => ({ change: -0.3, moves: [
    { teamId: 11, teamNumber: 1, fromName: "Dr. Rao", fromScore: 0.6, toFacultyId: 2, toName: "Dr. Sen", toScore: 0.5, matchedArea: "water" },
    { teamId: 12, teamNumber: 2, fromName: "Dr. Sen", fromScore: 0.7, toFacultyId: 1, toName: "Dr. Rao", toScore: 0.5, matchedArea: "soil" }] });
  answers["POST /teams/11/what-if"] = (body) => {
    expect(body).toEqual({ facultyId: 2, reason: "Asked for it",
      moves: [{ teamId: 11, facultyId: 2 }, { teamId: 12, facultyId: 1 }] });
    return null;
  };
  window.location.hash = "#/rounds/1";
  await signIn("COORDINATOR");

  await userEvent.click(await screen.findByText("What if this team got someone else?"));
  await userEvent.click(screen.getByRole("button", { name: "Show what would change" }));
  expect(await screen.findByText("1 other team would move")).toBeTruthy();
  expect(screen.getByText("Total fit −0.30")).toBeTruthy();
  await userEvent.type(screen.getAllByLabelText("Reason")[0]!, "Asked for it");
  await userEvent.click(screen.getByRole("button", { name: "Make these changes" }));
  expect(await screen.findByText("Changes made.")).toBeTruthy();
  expect(sent).toContain("POST /teams/11/what-if");
});

test("a new password is used from then on", async () => {
  answers["GET /rounds"] = () => [];
  await signIn("STUDENT");
  await userEvent.click(await screen.findByRole("link", { name: "Password" }));
  await userEvent.type(screen.getByLabelText("Current password"), "password");
  await userEvent.type(screen.getByLabelText(/^New password(?! again)/), "a longer one");
  await userEvent.type(screen.getByLabelText("New password again"), "a longer two");
  await userEvent.click(screen.getByRole("button", { name: "Change password" }));
  expect((await screen.findByRole("alert")).textContent).toBe("The two new passwords are not the same");

  answers["PUT /me/password"] = (body) => {
    expect(body).toEqual({ current: "password", next: "a longer one" });
    return new Response(null, { status: 204 });
  };
  await userEvent.clear(screen.getByLabelText("New password again"));
  await userEvent.type(screen.getByLabelText("New password again"), "a longer one");
  await userEvent.click(screen.getByRole("button", { name: "Change password" }));
  expect((await screen.findByRole("status")).textContent).toBe("Password changed.");
  await userEvent.click(screen.getByRole("link", { name: "Reports" }));
  expect(authorization).toBe("Basic " + btoa("me@test.edu:a longer one"));
});
