"""Runs one whole round against a freshly started demo stack, with the real NLP service.

    docker compose up --build --wait
    python3 scripts/smoke.py [--selection-only | --keep-open]

Uses only the standard library. To look around in the UI, --selection-only stops while students are
still choosing, and --keep-open stops with projects running.
"""

import base64
import io
import json
import sys
import time
import urllib.error
import urllib.request
import zipfile
from datetime import UTC, datetime, timedelta
from xml.sax.saxutils import escape

URL = "http://localhost:8080/api"
BOSS = "coordinator@example.edu"
# The figures here are invented, like everything else in the demo.
REPORT = """Our project helps small farms decide when to water. We placed 12 soil moisture probes in two
fields and sent a reading every 15 minutes over LoRa to a gateway in the farm house.

The first version drained its battery in 3 days, because the radio stayed awake between readings.
We changed the firmware so that the board sleeps, and the battery then lasted for the whole
6 week trial. Two probes failed after heavy rain and were sealed again with epoxy.

We compared the advice of the system with the farmer's own schedule. The fields that followed the
system used less water, while the farmer saw no difference in the crop. The trial was short and
covered one season only, so we cannot say how the system behaves in a dry year. Next we want to add
a weather forecast, so that the system does not ask for water just before it rains."""


IDEAS = [
    ("Phishing warnings in plain words", "A browser add-on that explains to older people why a "
     "message looks like a scam, and learns from the ones they report."),
    ("Bus arrival times without GPS", "Estimate when the next college bus comes from the phones of "
     "students who are already on it, without storing where anyone has been."),
    ("Reading X-rays with little data", "Find signs of pneumonia in chest images with a model that "
     "was trained on only a few hundred labelled pictures."),
]


def call(method, path, user, body=None, expect=None):
    request = urllib.request.Request(
        URL + path,
        method=method,
        data=None if body is None else json.dumps(body).encode(),
        headers={
            "Authorization": "Basic " + base64.b64encode(f"{user}:demo-password".encode()).decode(),
            "Content-Type": "application/json",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            status, text = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, text = error.code, error.read()
    data = json.loads(text) if text else None
    if expect is None and status >= 400 or expect is not None and status != expect:
        raise SystemExit(f"{method} {path} as {user}: {status} {data}")
    return data


def word_file(text):
    """The smallest .docx that Word would open: one paragraph per line, no styles."""
    body = "".join(f"<w:p><w:r><w:t>{escape(line)}</w:t></w:r></w:p>" for line in text.splitlines())
    office = "http://schemas.openxmlformats.org"
    main = "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"
    file = io.BytesIO()
    with zipfile.ZipFile(file, "w") as archive:
        archive.writestr("[Content_Types].xml", f'''<Types xmlns="{office}/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Override PartName="/word/document.xml" ContentType="{main}"/></Types>''')
        archive.writestr("_rels/.rels", f'''<Relationships xmlns="{office}/package/2006/relationships">
<Relationship Id="r1" Type="{office}/officeDocument/2006/relationships/officeDocument"
 Target="word/document.xml"/></Relationships>''')
        archive.writestr("word/document.xml", f'''<w:document
 xmlns:w="{office}/wordprocessingml/2006/main"><w:body>{body}</w:body></w:document>''')
    return file.getvalue()


def upload(team_id, user):
    head = b'--cut\r\nContent-Disposition: form-data; name="file"; filename="proposal.docx"\r\n\r\n'
    request = urllib.request.Request(
        f"{URL}/teams/{team_id}/reports/file",
        data=head + word_file(REPORT) + b"\r\n--cut--\r\n",
        headers={
            "Authorization": "Basic " + base64.b64encode(f"{user}:demo-password".encode()).decode(),
            "Content-Type": "multipart/form-data; boundary=cut",
        },
    )
    with urllib.request.urlopen(request, timeout=120) as response:
        return json.load(response)


def question_the_matching(name, faculty):
    """With one place per supervisor not every team gets the best person, so there is something to ask."""
    for f in faculty.values():
        call("PUT", f"/faculty/{f['id']}", BOSS, f | {"capacity": 1})
    round_id = call("POST", "/rounds", BOSS, {"name": name, "teamSize": 4, "skillWeight": 0.15})["round"]["id"]
    call("POST", f"/rounds/{round_id}/group", BOSS)
    print("\nOne place per supervisor:")
    options = call("GET", f"/rounds/{round_id}/match-options", BOSS)
    for way in options:
        print(f"  {'Protect weak matches' if way['protectWeak'] else 'Best overall fit':<20} average "
              f"{way['average']:.3f}, weakest {way['weakest']:.2f}, {way['weakMatches']} of {way['teams']} weak")
    teams = call("POST", f"/rounds/{round_id}/match", BOSS, {"protectWeak": False})["teams"]
    weakest = min(t["supervision"]["score"] for t in teams)
    assert abs(weakest - options[0]["weakest"]) < 1e-6, "matching does what the comparison showed"
    found = call("GET", f"/rounds/{round_id}/bottlenecks", BOSS)["bottlenecks"]
    assert found and all(b["gain"] > 0 for b in found)
    for b in found:
        print(f"  one more place for {b['name']}: {b['gain']:+.2f}, teams that change: {len(b['moves'])}")

    # Give the weakest team the person who fits best, who is taken by somebody else.
    team = min(teams, key=lambda t: t["supervision"]["score"])
    wanted = team["supervision"]["candidates"][0]["facultyId"]
    path = f"/teams/{team['id']}/what-if"
    answer = call("GET", f"{path}?facultyId={wanted}", BOSS)
    moves = [{"teamId": m["teamId"], "facultyId": m["toFacultyId"]} for m in answer["moves"]]
    assert len(moves) > 1 and answer["change"] <= 0, "the best overall fit cannot be improved"
    call("POST", path, BOSS, {"facultyId": wanted, "reason": "Incomplete", "moves": moves[1:]}, 409)
    call("POST", path, BOSS, {"facultyId": wanted, "reason": "Knows the client", "moves": moves})
    expected = {t["id"]: t["supervision"]["facultyId"] for t in teams} | {
        m["teamId"]: m["facultyId"] for m in moves}
    teams = call("GET", f"/rounds/{round_id}", BOSS)["teams"]
    assert {t["id"]: t["supervision"]["facultyId"] for t in teams} == expected, "only the shown moves were made"
    print(f"  giving team {team['number']} to {faculty[wanted]['name']}: other teams moved: {len(moves) - 1}, "
          f"total fit {answer['change']:+.2f}")
    for f in faculty.values():
        call("PUT", f"/faculty/{f['id']}", BOSS, f)


def main():
    page = urllib.request.urlopen(URL.removesuffix("/api") + "/").read()
    assert b'<div id="root">' in page, "the web page is served"
    selection_only = "--selection-only" in sys.argv
    keep_open = "--keep-open" in sys.argv
    students = {s["id"]: s for s in call("GET", "/students", BOSS)}
    faculty = {f["id"]: f for f in call("GET", "/faculty", BOSS)}
    name = f"Final year projects, round {len(call('GET', '/rounds', BOSS)) + 1}"
    round_id = call("POST", "/rounds", BOSS, {"name": name, "teamSize": 4, "skillWeight": 0.15,
                                              "academicYear": "2026-27", "semester": "Odd"})["round"]["id"]
    tomorrow = (datetime.now(UTC) + timedelta(days=1)).isoformat()
    call("PUT", f"/rounds/{round_id}/selection", BOSS, {"deadline": tomorrow})

    print("Students look for a supervisor themselves:")
    for student, (title, idea) in zip(students.values(), IDEAS):
        call("PUT", f"/rounds/{round_id}/idea", student["email"], {"title": title, "description": idea})
        closest = call("GET", f"/rounds/{round_id}/recommendations", student["email"])
        assert len(closest) == 5 and all(r["freePlaces"] > 0 for r in closest)
        call("POST", f"/rounds/{round_id}/requests", student["email"], {"facultyId": closest[0]["facultyId"]})
        print(f"  {title} -> {closest[0]['name']} ({closest[0]['matchedArea']}, {closest[0]['score']:.2f})")
        member = faculty[closest[0]["facultyId"]]["email"]
        incoming = next(r for r in call("GET", "/requests", member) if r["title"] == title)
        call("GET", f"/rounds/{round_id}/participants", student["email"], expect=403)
        if title == IDEAS[-1][0]:
            if selection_only:
                continue
            call("POST", f"/requests/{incoming['id']}/reject", member, {"reason": "No time this term"})
        else:
            call("POST", f"/requests/{incoming['id']}/approve", member)
    if selection_only:
        print(f"\nStudent: {student['email']}\nSupervisor: {member}\nCoordinator: {BOSS}")
        return

    # What the deadline does by itself: group and match everyone who has no supervisor.
    ended = call("POST", f"/rounds/{round_id}/selection/end", BOSS)
    assert ended["round"]["status"] == "MATCHED", ended["round"]["status"]
    teams = ended["teams"]
    assert sum(t["selfChosen"] for t in teams) == len(IDEAS) - 1
    placed = sorted(m["id"] for t in teams for m in t["members"])
    assert placed == sorted(students), "everyone is in exactly one team"
    print(f"{len(teams)} teams for {len(placed)} students")

    def supervisor_of(team):
        return faculty[team["supervision"]["facultyId"]]

    # Refuse where there is a decent second choice, so the demo shows a realistic replacement.
    refused = max((t for t in teams if not t["selfChosen"]),
                  key=lambda t: t["supervision"]["candidates"][1]["score"])
    first = supervisor_of(refused)
    call("POST", f"/supervisions/{refused['supervision']['id']}/decline", first["email"],
         {"reason": "On leave next term"})
    teams = call("POST", f"/rounds/{round_id}/match", BOSS)["teams"]
    replaced = next(t for t in teams if t["id"] == refused["id"])
    assert supervisor_of(replaced)["id"] != first["id"], "a refusal is respected"
    loads = [sum(supervisor_of(t)["id"] == f for t in teams) for f in faculty]
    assert all(n <= f["capacity"] for n, f in zip(loads, faculty.values())), "nobody is overbooked"
    for team in teams:
        if team["selfChosen"]:
            continue
        print(f"  team {team['number']:>2} {', '.join(team['keywords'])[:44]:<44} -> "
              f"{supervisor_of(team)['name']} ({team['supervision']['matchedArea']})")
        call("POST", f"/supervisions/{team['supervision']['id']}/accept", supervisor_of(team)["email"])
    call("POST", f"/rounds/{round_id}/activate", BOSS)

    team = max(teams, key=lambda t: "agriculture" in " ".join(t["keywords"]))
    student = students[team["members"][0]["id"]]["email"]
    outsider = students[next(t for t in teams if t is not team)["members"][0]["id"]]["email"]
    report = upload(team["id"], student)
    assert "12 soil moisture probes" in report["content"], "the text was read from the Word file"
    call("GET", f"/teams/{team['id']}/reports", outsider, expect=404)
    deadline = time.time() + 180
    while report["summaryStatus"] == "PENDING" and time.time() < deadline:
        time.sleep(1)
        report = call("GET", f"/teams/{team['id']}/reports", student)[0]
    assert report["summaryStatus"] == "READY", report["summaryStatus"]
    print(f"\nSummary ({report['summaryMethod']}, {report['summaryModel']}):\n{report['summary']}")

    teams = call("POST", f"/rounds/{round_id}/panels", BOSS, {"size": 2})["teams"]
    by_name = {f["name"]: f for f in faculty.values()}
    for t in teams:
        names = [e["facultyName"] for e in t["evaluations"]]
        assert len(set(names)) == 2 and supervisor_of(t)["name"] not in names
    panels = [sum(f["name"] == e["facultyName"] for t in teams for e in t["evaluations"]) for f in faculty.values()]
    print(f"\n{len(teams)} evaluation panels of 2, with {min(panels)} to {max(panels)} per person")
    if keep_open:
        print(f"\nStudent: {student}\nSupervisor: {supervisor_of(team)['email']}\nCoordinator: {BOSS}")
        return

    call("POST", f"/rounds/{round_id}/close", BOSS, expect=409)
    for t in teams:
        writer, reader = students[t["members"][0]["id"]]["email"], supervisor_of(t)["email"]
        for report in call("GET", f"/teams/{t['id']}/reports", reader):
            call("POST", f"/reports/{report['id']}/review", reader, {"approved": True})
        while len(call("GET", f"/teams/{t['id']}/reports", reader)) < 3:
            new = call("POST", f"/teams/{t['id']}/reports", writer, {"content": REPORT}, 201)
            call("POST", f"/reports/{new['id']}/review", reader, {"approved": True})
    call("POST", f"/rounds/{round_id}/close", BOSS, expect=409)
    for t in teams:
        for e in t["evaluations"]:
            call("POST", f"/evaluations/{e['id']}", by_name[e["facultyName"]]["email"],
                 {"mark": 75, "comment": "Clear and honest about its limits"})
    status = call("POST", f"/rounds/{round_id}/close", BOSS)["round"]["status"]
    print(f"\nRound {status}")

    question_the_matching(name + ", tight", faculty)


if __name__ == "__main__":
    main()
