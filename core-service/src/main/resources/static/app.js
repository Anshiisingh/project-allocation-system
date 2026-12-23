// A small client without a framework. Text from the server is only ever added as text nodes
// (see `el`), so nothing a student types can become markup.

const app = document.getElementById("app");
const message = document.getElementById("message");
const who = document.getElementById("who");
const signOut = document.getElementById("sign-out");

// Kept in memory only: a reload signs you out, and nothing is left on a shared computer.
let credentials = null;
let me = null;
let roundId = null;
let facultyList = [];

function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (key.startsWith("on")) node.addEventListener(key.slice(2), value);
    else if (key in node) node[key] = value;
    else node.setAttribute(key, value);
  }
  node.append(...children.flat(Infinity).filter((c) => c !== null && c !== undefined && c !== false));
  return node;
}

function say(text, isError = false) {
  message.hidden = !text;
  message.textContent = text;
  message.className = isError ? "error" : "";
}

async function api(method, path, body) {
  const response = await fetch("/api" + path, {
    method,
    headers: {
      Authorization: "Basic " + credentials,
      ...(body ? { "Content-Type": "application/json" } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) {
    const fallback = response.status === 401 ? "Wrong email or password" : "Request failed (" + response.status + ")";
    throw new Error(data?.detail || fallback);
  }
  return data;
}

// Runs an action with its button disabled, then redraws. Errors are shown, never swallowed.
function action(label, run, { plain = false, busy = "Working…" } = {}) {
  const button = el("button", { type: "button", className: plain ? "plain" : "" }, label);
  button.addEventListener("click", () => perform(button, busy, run));
  return button;
}

async function perform(button, busy, run) {
  const label = button.textContent;
  button.disabled = true;
  button.textContent = busy;
  try {
    const done = await run();
    if (done === false) return; // cancelled
    say(typeof done === "string" ? done : "");
    await show();
  } catch (error) {
    say(error.message, true);
  } finally {
    button.disabled = false;
    button.textContent = label;
  }
}

function form(fields, submitLabel, onSubmit, busy = "Saving…") {
  const button = el("button", { type: "submit" }, submitLabel);
  const node = el("form", {}, fields, el("p", {}, button));
  node.addEventListener("submit", (event) => {
    event.preventDefault();
    perform(button, busy, () => onSubmit(Object.fromEntries(new FormData(node))));
  });
  return node;
}

let fieldNumber = 0;
function field(label, input) {
  input.id = "field-" + ++fieldNumber;
  return [el("label", { htmlFor: input.id }, label), input];
}

// --- sign in

function signIn() {
  me = null;
  credentials = null;
  roundId = null;
  who.textContent = "";
  signOut.hidden = true;
  app.replaceChildren(
    el("section", { className: "card narrow" },
      el("h1", {}, "Sign in"),
      form(
        [
          field("Email", el("input", { name: "email", type: "email", required: true, autocomplete: "username" })),
          field("Password", el("input", { name: "password", type: "password", required: true, autocomplete: "current-password" })),
        ],
        "Sign in",
        async ({ email, password }) => {
          const bytes = new TextEncoder().encode(email + ":" + password);
          credentials = btoa(String.fromCharCode(...bytes));
          me = await api("GET", "/me");
          who.textContent = me.email + " · " + me.role.toLowerCase();
          signOut.hidden = false;
        },
        "Signing in…",
      ),
    ),
  );
}

// --- shared pieces

const STEPS = {
  DRAFT: "Students enrolled",
  GROUPED: "Teams formed",
  MATCHED: "Supervisors proposed",
  ACTIVE: "Projects running",
  CLOSED: "Finished",
};

function steps(status) {
  return el("ol", { className: "steps" },
    Object.entries(STEPS).map(([key, label]) =>
      el("li", key === status ? { className: "now", "aria-current": "step" } : {}, label)));
}

function members(team) {
  return el("ul", { className: "members" },
    team.members.map((m) =>
      el("li", {},
        el("strong", {}, m.name),
        el("div", {}, m.interests),
        el("div", { className: "muted small" }, m.skills.join(", ")))));
}

function topic(team) {
  return team.topicTitle && el("div", {}, el("strong", {}, team.topicTitle), el("p", {}, team.topicAbstract));
}

const STAGES = { PROPOSAL: "Proposal", MIDTERM: "Mid-term report", FINAL: "Final report" };
const REVIEWS = { PENDING: "waiting for review", APPROVED: "approved", CHANGES_REQUESTED: "changes requested" };

function summaryOf(report) {
  if (report.summaryStatus === "PENDING") {
    return el("p", { className: "muted" }, "The summary is being written.");
  }
  if (report.summaryStatus === "FAILED") {
    return el("p", {}, "The summary could not be written. ",
      action("Try again", () => api("POST", `/reports/${report.id}/summary`), { plain: true }));
  }
  const flagged = report.summarySentences.filter((s) => s.unsupportedNumbers);
  return el("div", {},
    el("p", { className: "prose" }, report.summary),
    el("p", { className: "muted small" },
      report.summaryMethod === "abstractive"
        ? "Written by a model (" + report.summaryModel + "). Check it against the report."
        : "Sentences picked from the report (" + report.summaryModel + ")."),
    flagged.map((s) => el("p", { className: "warn" },
      `Check this: "${s.sentence}" mentions ${s.unsupportedNumbers}, which is not in the report.`)),
    el("details", {},
      el("summary", {}, "Where each sentence comes from"),
      el("div", { className: "scroll" }, el("table", {},
        el("tr", {}, el("th", {}, "Summary"), el("th", {}, "Closest sentence in the report"), el("th", { className: "num" }, "Similarity")),
        report.summarySentences.map((s) => el("tr", {},
          el("td", {}, s.sentence), el("td", {}, s.source), el("td", { className: "num" }, s.support.toFixed(2))))))));
}

function reportCard(report, canReview) {
  return el("section", { className: "card" },
    el("div", { className: "row spread" },
      el("h2", {}, STAGES[report.stage]),
      el("span", { className: report.review === "CHANGES_REQUESTED" ? "warn" : "muted" }, REVIEWS[report.review])),
    report.reviewComment && el("p", {}, "Supervisor: " + report.reviewComment),
    el("h3", {}, "Summary"),
    summaryOf(report),
    el("details", {}, el("summary", {}, "Full report"), el("p", { className: "prose" }, report.content)),
    canReview && report.review === "PENDING" && el("div", { className: "row" },
      action("Approve", () => api("POST", `/reports/${report.id}/review`, { approved: true })),
      action("Ask for changes", () => {
        const comment = prompt("What should the team change?");
        return comment ? api("POST", `/reports/${report.id}/review`, { approved: false, comment }) : false;
      }, { plain: true })));
}

// --- coordinator

function coordinatorView(rounds, detail) {
  return el("div", { className: "stack" },
    el("div", { className: "row spread" },
      el("h1", {}, detail ? detail.round.name : "Rounds"),
      el("div", { className: "row" },
        detail && el("button", { className: "plain", type: "button", onclick: () => { roundId = null; refresh(); } }, "All rounds"))),
    detail ? roundView(detail) : roundList(rounds));
}

function roundList(rounds) {
  return el("div", { className: "stack" },
    rounds.map((r) => el("section", { className: "card row spread" },
      el("div", {}, el("h2", {}, r.name), el("span", { className: "muted" }, STEPS[r.status])),
      el("button", { type: "button", className: "plain", onclick: () => { roundId = r.id; refresh(); } }, "Open"))),
    el("section", { className: "card" },
      el("h2", {}, "New round"),
      el("p", { className: "muted" }, "Every registered student is enrolled."),
      form(
        [
          field("Name", el("input", { name: "name", required: true, maxLength: 120 })),
          field("Largest team size", el("input", { name: "teamSize", type: "number", min: 2, max: 10, value: 4, required: true })),
          field("Weight on varied skills (0 = shared interests only)",
            el("input", { name: "skillWeight", type: "number", min: 0, max: 2, step: 0.05, value: 0.15, required: true })),
        ],
        "Create round",
        async (f) => {
          const created = await api("POST", "/rounds", { name: f.name, teamSize: Number(f.teamSize), skillWeight: Number(f.skillWeight) });
          roundId = created.round.id;
        })),
    addSupervisor());
}

function addSupervisor() {
  const orcid = el("input", { placeholder: "0000-0002-1825-0097", autocomplete: "off" });
  const expertise = el("textarea", { name: "expertise", required: true, maxLength: 4000 });
  const note = el("p", { className: "muted small", role: "status" });
  const lookUp = el("button", { type: "button", className: "plain" }, "Suggest from publications");
  // Fills in the form instead of redrawing the page, so `action` does not fit here.
  lookUp.addEventListener("click", async () => {
    lookUp.disabled = true;
    note.textContent = "Reading publications…";
    try {
      const found = await api("GET", "/faculty/expertise?orcid=" + encodeURIComponent(orcid.value.trim()));
      if (found.expertise.length) expertise.value = found.expertise.join(", ");
      note.textContent = found.titles.length
        ? `Suggested from ${found.titles.length} titles. Please check and edit it.`
        : "This ORCID record has no public works.";
    } catch (error) {
      note.textContent = error.message;
    } finally {
      lookUp.disabled = false;
    }
  });
  return el("details", { className: "card" },
    el("summary", {}, "Add a supervisor"),
    form(
      [
        field("Name", el("input", { name: "name", required: true, maxLength: 200 })),
        field("Email", el("input", { name: "email", type: "email", required: true })),
        field("Department", el("input", { name: "department", required: true, maxLength: 200 })),
        field("ORCID iD (optional, only used to suggest the expertise)", orcid),
        el("p", {}, lookUp), note,
        field("Expertise, separated by commas", expertise),
        field("How many teams at most", el("input", { name: "capacity", type: "number", min: 0, max: 100, value: 2, required: true })),
        field("First password", el("input", { name: "password", type: "password", minLength: 8, maxLength: 72, required: true, autocomplete: "new-password" })),
      ],
      "Add supervisor",
      async (f) => {
        await api("POST", "/faculty", { ...f, capacity: Number(f.capacity) });
        return f.name + " was added.";
      }));
}

function roundView({ round, teams, events }) {
  const post = (path) => async () => { await api("POST", `/rounds/${round.id}/${path}`); };
  const unmatched = teams.filter((t) => !t.supervision).length;
  const accepted = teams.filter((t) => t.supervision?.status === "ACCEPTED").length;
  const actions = {
    DRAFT: [action("Form teams", post("group"), { busy: "Forming teams…" })],
    GROUPED: [
      action("Propose supervisors", post("match"), { busy: "Matching…" }),
      action("Form teams again", post("group"), { plain: true, busy: "Forming teams…" }),
    ],
    MATCHED: [
      unmatched > 0 && action(`Match ${unmatched} remaining`, post("match"), { busy: "Matching…" }),
      accepted === teams.length && action("Start projects", post("activate")),
    ],
    ACTIVE: [action("Close round", post("close"))],
    CLOSED: [],
  }[round.status];

  return el("div", { className: "stack" },
    el("section", { className: "card" },
      steps(round.status),
      el("div", { className: "row" }, actions,
        el("span", { className: "muted" },
          teams.length ? `${teams.length} teams, ${accepted} with an accepted supervisor` : "No teams yet"))),
    round.status === "GROUPED" && swapForm(round, teams),
    round.status === "ACTIVE" && !teams.some((t) => t.evaluations.some((e) => e.mark !== null)) && panelForm(round, teams),
    el("div", { className: "teams" }, teams.map((t) => coordinatorTeam(round, t))),
    el("details", { className: "card" },
      el("summary", {}, "History"),
      el("div", { className: "scroll" }, el("table", {}, events.map((e) => el("tr", {},
        el("td", {}, new Date(e.at).toLocaleString()), el("td", {}, e.action), el("td", {}, e.detail), el("td", {}, e.actor)))))));
}

function panelForm(round, teams) {
  const formed = teams.some((t) => t.evaluations.length > 0);
  return el("details", { className: "card", open: !formed },
    el("summary", {}, formed ? "Form the evaluation panels again" : "Form evaluation panels"),
    el("p", { className: "muted" }, "Each final report is marked by people who know the field but do not supervise the team."),
    form(
      [field("Evaluators per team", el("input", { name: "size", type: "number", min: 1, max: 5, value: 2, required: true }))],
      "Form panels",
      async (f) => { await api("POST", `/rounds/${round.id}/panels`, { size: Number(f.size) }); },
      "Forming panels…"));
}

function marks(team) {
  const given = team.evaluations.filter((e) => e.mark !== null);
  const average = given.reduce((sum, e) => sum + e.mark, 0) / given.length;
  return team.evaluations.length > 0 && el("div", { className: "supervisor" },
    el("strong", {}, "Evaluation panel"),
    team.evaluations.map((e) => el("p", { className: "small" },
      e.facultyName + (e.matchedArea ? `, on “${e.matchedArea}”` : "") + (e.mark === null ? ": no mark yet" : `: ${e.mark}/100. ${e.comment}`))),
    given.length > 1 && el("p", {}, `Average ${average.toFixed(1)}/100`));
}

function swapForm(round, teams) {
  const options = () => teams.map((t) => el("optgroup", { label: "Team " + t.number },
    t.members.map((m) => el("option", { value: m.id }, m.name))));
  return el("details", { className: "card" },
    el("summary", {}, "Swap two students"),
    form(
      [
        field("First student", el("select", { name: "a" }, options())),
        field("Second student", el("select", { name: "b" }, options())),
      ],
      "Swap",
      async (f) => { await api("POST", `/rounds/${round.id}/swap`, { firstStudentId: Number(f.a), secondStudentId: Number(f.b) }); }));
}

// Below this, a match in the demo data was usually off topic. A prompt to look, not a verdict.
const WEAK_MATCH = 0.25;

function coordinatorTeam(round, team) {
  const s = team.supervision;
  const open = round.status === "GROUPED" || round.status === "MATCHED";
  return el("section", { className: "card" },
    el("h2", {}, "Team " + team.number),
    el("p", { className: "muted" }, team.keywords.join(" · ")),
    topic(team),
    members(team),
    el("p", { className: "muted small" },
      team.cohesion === null
        ? "Changed by hand"
        : `Shared interest ${team.cohesion.toFixed(2)} · skill variety ${Math.round(team.skillDiversity * 100)}%`),
    s && el("div", { className: "supervisor" },
      el("div", { className: "row spread" }, el("strong", {}, s.facultyName),
        el("span", { className: "muted" }, s.status === "ACCEPTED" ? "accepted" : "waiting for answer")),
      s.source === "MANUAL"
        ? el("p", { className: "small muted" }, "Chosen by the coordinator")
        : el("p", { className: "small" }, `${s.rank === 1 ? "Closest match" : `Match number ${s.rank}`} (${s.score.toFixed(2)}), on “${s.matchedArea}”`),
      s.score !== null && s.score < WEAK_MATCH && el("p", { className: "small warn" }, "Weak match. Worth checking by hand."),
      s.candidates.length > 0 && el("details", {},
        el("summary", {}, "Closest supervisors"),
        el("table", {}, s.candidates.map((c) => el("tr", {},
          el("td", {}, c.name), el("td", {}, c.matchedArea), el("td", { className: "num" }, c.score.toFixed(2))))))),
    marks(team),
    team.refusals.map((r) => el("p", { className: "small warn" }, `${r.facultyName} declined: ${r.reason}`)),
    open && el("details", {},
      el("summary", {}, "Choose a supervisor by hand"),
      form(
        [
          field("Supervisor", el("select", { name: "facultyId" },
            facultyList.map((f) => el("option", { value: f.id }, `${f.name}: ${f.expertise}`)))),
          field("Reason", el("input", { name: "reason", required: true, maxLength: 500 })),
        ],
        "Assign",
        (f) => api("PUT", `/teams/${team.id}/supervisor`, { facultyId: Number(f.facultyId), reason: f.reason }))));
}

// --- student and faculty

function personView(details) {
  if (details.length === 0) {
    return el("section", { className: "card wide" },
      el("h1", {}, "Nothing here yet"),
      el("p", {}, me.role === "STUDENT"
        ? "You will see your team once the coordinator adds you to a round."
        : "Teams appear here when you are proposed as their supervisor."));
  }
  return el("div", { className: "wide stack" }, details.map(({ round, teams }) =>
    el("div", { className: "stack" },
      el("section", { className: "card" }, el("h1", {}, round.name), steps(round.status)),
      teams.map((t) => (me.role === "STUDENT" ? studentTeam(round, t) : facultyTeam(round, t))))));
}

function studentTeam(round, team) {
  const s = team.supervision;
  const last = team.reports.at(-1);
  const approved = team.reports.filter((r) => r.review === "APPROVED").length;
  const next = Object.values(STAGES)[approved];
  return el("div", { className: "stack" },
    el("section", { className: "card" },
      el("h2", {}, "Your team"), topic(team), members(team),
      el("p", {}, s ? `Supervisor: ${s.facultyName}${s.status === "PROPOSED" ? " (not confirmed yet)" : ""}` : "No supervisor yet"),
      marks(team)),
    !s && (round.status === "GROUPED" || round.status === "MATCHED") && el("section", { className: "card" },
      el("h2", {}, team.topicTitle ? "Change your topic" : "Propose a topic"),
      el("p", { className: "muted" }, "Supervisors are matched on this. Without it, your team’s interests are used."),
      form(
        [
          field("Title", el("input", { name: "title", required: true, maxLength: 200, value: team.topicTitle ?? "" })),
          field("What do you want to build?", el("textarea", { name: "description", required: true, maxLength: 4000, value: team.topicAbstract ?? "" })),
        ],
        "Save topic", (f) => api("PUT", `/teams/${team.id}/topic`, f))),
    round.status === "ACTIVE" && next && last?.review !== "PENDING" && el("section", { className: "card" },
      el("h2", {}, "Submit: " + next),
      form([field("Report text", el("textarea", { name: "content", required: true, minLength: 50, maxLength: 200000 }))],
        "Submit report", async (f) => { await api("POST", `/teams/${team.id}/reports`, f); return "Report submitted."; })),
    team.reports.toReversed().map((r) => reportCard(r, false)));
}

function facultyTeam(round, team) {
  const s = team.supervision;
  const mine = team.evaluations.find((e) => e.mine); // set only for a panel member
  const finished = team.reports.some((r) => r.stage === "FINAL" && r.review === "APPROVED");
  return el("div", { className: "stack" },
    el("section", { className: "card" },
      el("div", { className: "row spread" },
        el("h2", {}, "Team " + team.number),
        el("span", { className: "muted" }, mine ? "You are on the evaluation panel" : s.status === "PROPOSED" ? "You are proposed as supervisor" : "You are the supervisor")),
      topic(team), members(team),
      mine && el("p", {}, mine.mark !== null ? `Your mark: ${mine.mark}/100. ${mine.comment}`
        : finished ? "" : "You can give a mark once the final report is approved."),
      mine && finished && round.status === "ACTIVE" && form(
        [
          field("Mark (0 to 100)", el("input", { name: "mark", type: "number", min: 0, max: 100, required: true, value: mine.mark ?? "" })),
          field("Comment for the team", el("textarea", { name: "comment", required: true, maxLength: 2000, value: mine.comment ?? "" })),
        ],
        "Save mark",
        async (f) => { await api("POST", "/evaluations/" + mine.id, { mark: Number(f.mark), comment: f.comment }); return "Mark saved."; }),
      !mine && s.status === "PROPOSED" && el("div", { className: "row" },
        action("Accept", () => api("POST", `/supervisions/${s.id}/accept`)),
        action("Decline", () => {
          const reason = prompt("Why are you declining? The coordinator will see this.");
          return reason ? api("POST", `/supervisions/${s.id}/decline`, { reason }) : false;
        }, { plain: true }))),
    team.reports.toReversed().map((r) => reportCard(r, !mine && round.status === "ACTIVE")));
}

// --- drawing

let poll = null;

async function show() {
  clearTimeout(poll);
  if (!me) return signIn();
  const rounds = await api("GET", "/rounds");
  if (me.role === "COORDINATOR") {
    const detail = roundId ? await api("GET", "/rounds/" + roundId) : null;
    facultyList = await api("GET", "/faculty");
    app.replaceChildren(coordinatorView(rounds, detail));
    return;
  }
  const details = await Promise.all(rounds.map((r) => api("GET", "/rounds/" + r.id)));
  const teams = details.flatMap((d) => d.teams);
  await Promise.all(teams.map(async (t) => { t.reports = await api("GET", `/teams/${t.id}/reports`); }));
  app.replaceChildren(personView(details));
  // Summaries are written in the background. Look again soon, unless someone is typing.
  if (teams.some((t) => t.reports.some((r) => r.summaryStatus === "PENDING"))) {
    poll = setTimeout(() => {
      if (!["INPUT", "TEXTAREA"].includes(document.activeElement?.tagName)) refresh();
    }, 3000);
  }
}

function refresh() {
  say("");
  show().catch((error) => say(error.message, true));
}

signOut.addEventListener("click", () => { say(""); clearTimeout(poll); signIn(); });
signIn();
