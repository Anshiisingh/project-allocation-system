package dev.allocation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Questioning a proposal: other ways to match, other supervisors, and more places. */
class InsightTests extends ApiTest {

    @Test
    void aCoordinatorComparesTwoWaysToMatchBeforeChoosingOne() throws Exception {
        long round = newRound("Compare");
        call("GET", "/api/rounds/" + round + "/match-options", BOSS, null).expect(409);
        call("POST", "/api/rounds/" + round + "/group", BOSS, null).expect(200);
        Result options = call("GET", "/api/rounds/" + round + "/match-options", BOSS, null).expect(200);
        assertThat(options.<List<Boolean>>read("$[*].protectWeak")).containsExactly(false, true);
        assertThat(options.<List<Double>>read("$[*].average")).containsExactly(0.7, 0.5);
        assertThat(count("supervision")).isZero();

        Result matched = call("POST", "/api/rounds/" + round + "/match", BOSS,
                Map.of("protectWeak", true)).expect(200);
        assertThat(matched.<Boolean>read("$.round.protectWeak")).isTrue();
        assertThat(nlp.lastMatch.protectWeak()).isTrue();
        // The choice stays, so a team that is matched again after a refusal is treated the same way.
        addFaculty("f2", 1);
        answer("f0@test.edu", round, false);
        call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(200);
        assertThat(nlp.lastMatch.protectWeak()).isTrue();
    }

    @Test
    void whatIfShowsEveryMoveAndIsCarriedOutOnlyAsShown() throws Exception {
        long round = matchedRound("What if");
        Result before = call("GET", "/api/rounds/" + round, BOSS, null);
        long team1 = before.id("$.teams[0].id");
        long team2 = before.id("$.teams[1].id");
        String path = "/api/teams/" + team1 + "/what-if";
        call("GET", path + "?facultyId=" + faculty[0], BOSS, null).expect(409);
        call("GET", path + "?facultyId=999999", BOSS, null).expect(404);

        // Both supervisors are full, so giving the second one to team 1 moves team 2.
        Result shown = call("GET", path + "?facultyId=" + faculty[1], BOSS, null).expect(200);
        assertThat(shown.<List<Integer>>read("$.moves[*].teamNumber")).containsExactly(1, 2);
        assertThat(shown.<List<String>>read("$.moves[*].toName")).containsExactly("Dr. f1", "Dr. f0");
        assertThat(count("supervision")).isEqualTo(2);

        List<Map<String, Long>> moves = List.of(Map.of("teamId", team1, "facultyId", faculty[1]),
                Map.of("teamId", team2, "facultyId", faculty[0]));
        call("POST", path, BOSS, Map.of("facultyId", faculty[1], "reason", "Asked for it",
                "moves", moves.subList(0, 1))).expect(409);
        call("POST", path, BOSS, Map.of("facultyId", faculty[1], "reason", "", "moves", moves)).expect(400);
        call("POST", path, BOSS, Map.of("facultyId", faculty[1], "reason", "Asked for it",
                "moves", moves)).expect(204);

        Result after = call("GET", "/api/rounds/" + round, BOSS, null);
        assertThat(after.id("$.teams[0].supervision.facultyId")).isEqualTo(faculty[1]);
        assertThat(after.id("$.teams[1].supervision.facultyId")).isEqualTo(faculty[0]);
        assertThat(after.<List<String>>read("$.teams[*].supervision.source")).containsExactly("MANUAL", "MATCHED");
        assertThat(after.<String>read("$.events[0].detail"))
                .isEqualTo("Moved team 1 to Dr. f1, team 2 to Dr. f0. Reason: Asked for it");
    }

    @Test
    void whatIfNeverMovesATeamWhoseSupervisorAccepted() throws Exception {
        long round = matchedRound("Accepted");
        Result before = call("GET", "/api/rounds/" + round, BOSS, null);
        String path = "/api/teams/" + before.id("$.teams[0].id") + "/what-if?facultyId=" + faculty[1];
        answer("f1@test.edu", round, true);
        call("GET", path, BOSS, null).expect(409);
        call("GET", "/api/teams/" + before.id("$.teams[1].id") + "/what-if?facultyId=" + faculty[0], BOSS,
                null).expect(409);
        call("GET", path, "f0@test.edu", null).expect(403);
    }

    @Test
    void anAnswerGivenWhileTheChangeIsWorkedOutStopsIt() throws Exception {
        long round = matchedRound("Meanwhile");
        Result before = call("GET", "/api/rounds/" + round, BOSS, null);
        long team1 = before.id("$.teams[0].id");
        long proposal2 = before.id("$.teams[1].supervision.id");
        nlp.duringMatch = () -> unchecked("POST", "/api/supervisions/" + proposal2 + "/accept",
                "f1@test.edu", null, 204);
        call("POST", "/api/teams/" + team1 + "/what-if", BOSS, Map.of("facultyId", faculty[1],
                "reason", "x", "moves", List.of(Map.of("teamId", team1, "facultyId", faculty[1]),
                        Map.of("teamId", before.id("$.teams[1].id"), "facultyId", faculty[0])))).expect(409);
        assertThat(call("GET", "/api/rounds/" + round, BOSS, null)
                .id("$.teams[1].supervision.facultyId")).isEqualTo(faculty[1]);
    }

    @Test
    void bottlenecksCountOnlyWhatCanStillMove() throws Exception {
        long round = matchedRound("Bottleneck");
        String path = "/api/rounds/" + round + "/bottlenecks";
        Result found = call("GET", path, BOSS, null).expect(200);
        assertThat(found.<String>read("$.bottlenecks[0].name")).isEqualTo("Dr. f0");
        assertThat(found.<Double>read("$.bottlenecks[0].moves[0].toScore")).isEqualTo(0.5);
        // The places of the two proposed teams are up for discussion, so they count as free.
        assertThat(nlp.lastMatch.faculty()).allMatch(f -> f.capacity() == 1);

        answer("f0@test.edu", round, true);
        call("GET", path, BOSS, null).expect(200);
        assertThat(nlp.lastMatch.teams()).hasSize(1);
        assertThat(nlp.lastMatch.faculty().getFirst().capacity()).isZero();
        answer("f1@test.edu", round, true);
        assertThat(call("GET", path, BOSS, null).expect(200).<List<Object>>read("$.bottlenecks")).isEmpty();
        call("GET", path, "s0@test.edu", null).expect(403);
    }
}
