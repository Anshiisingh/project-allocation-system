"""Runs one whole round against a freshly started demo stack, with the real NLP service.

    docker compose up --build --wait
    python3 scripts/smoke.py [--keep-open]

Uses only the standard library. --keep-open stops with projects running, to look around in the UI.
"""

import base64
import json
import sys
import time
import urllib.error
import urllib.request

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


def main():
    keep_open = "--keep-open" in sys.argv
    students = {s["id"]: s for s in call("GET", "/students", BOSS)}
    faculty = {f["id"]: f for f in call("GET", "/faculty", BOSS)}
    name = f"Final year projects, round {len(call('GET', '/rounds', BOSS)) + 1}"
    round_id = call("POST", "/rounds", BOSS, {"name": name, "teamSize": 4, "skillWeight": 0.15})[
        "round"
    ]["id"]
    teams = call("POST", f"/rounds/{round_id}/group", BOSS)["teams"]
    placed = sorted(m["id"] for t in teams for m in t["members"])
    assert placed == sorted(students), "everyone is in exactly one team"
    print(f"{len(teams)} teams for {len(placed)} students")

    def supervisor_of(team):
        return faculty[team["supervision"]["facultyId"]]

    teams = call("POST", f"/rounds/{round_id}/match", BOSS)["teams"]
    # Refuse where there is a decent second choice, so the demo shows a realistic replacement.
    refused = max(teams, key=lambda t: t["supervision"]["candidates"][1]["score"])
    first = supervisor_of(refused)
    call("POST", f"/supervisions/{refused['supervision']['id']}/decline", first["email"],
         {"reason": "On leave next term"})
    teams = call("POST", f"/rounds/{round_id}/match", BOSS)["teams"]
    replaced = next(t for t in teams if t["id"] == refused["id"])
    assert supervisor_of(replaced)["id"] != first["id"], "a refusal is respected"
    loads = [sum(supervisor_of(t)["id"] == f for t in teams) for f in faculty]
    assert all(n <= f["capacity"] for n, f in zip(loads, faculty.values())), "nobody is overbooked"
    for team in teams:
        print(f"  team {team['number']:>2} {', '.join(team['keywords'])[:44]:<44} -> "
              f"{supervisor_of(team)['name']} ({team['supervision']['matchedArea']})")
        call("POST", f"/supervisions/{team['supervision']['id']}/accept", supervisor_of(team)["email"])
    call("POST", f"/rounds/{round_id}/activate", BOSS)

    team = max(teams, key=lambda t: "agriculture" in " ".join(t["keywords"]))
    student = students[team["members"][0]["id"]]["email"]
    outsider = students[next(t for t in teams if t is not team)["members"][0]["id"]]["email"]
    report = call("POST", f"/teams/{team['id']}/reports", student, {"content": REPORT}, 201)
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


if __name__ == "__main__":
    main()
