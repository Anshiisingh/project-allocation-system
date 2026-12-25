package dev.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import dev.allocation.round.SelectionDeadline;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Students choosing their own supervisor before the teams are formed, and the pages around it. */
class SelectionTests extends ApiTest {

    @Autowired SelectionDeadline deadline;

    @Test
    void anApprovedRequestBecomesAProjectAndTheRestAreGroupedAtTheDeadline() throws Exception {
        long round = selectingRound("Choice");
        call("GET", "/api/rounds/" + round + "/recommendations", "s0@test.edu", null).expect(409);
        ask(round, "s0@test.edu", faculty[0], 204);
        assertThat(nlp.lastRecommend.text()).isEqualTo("Water probes. Cheap and small");

        Result incoming = call("GET", "/api/requests", "f0@test.edu", null).expect(200);
        assertThat(incoming.<String>read("$[0].title")).isEqualTo("Water probes");
        assertThat(incoming.<String>read("$[0].studentEmail")).isEqualTo("s0@test.edu");
        assertThat(call("GET", "/api/dashboard/my-work", "f0@test.edu", null).<Integer>read("$.pendingRequests"))
                .isEqualTo(1);
        long request = incoming.id("$[0].id");
        call("POST", "/api/requests/" + request + "/approve", "f1@test.edu", null).expect(404);
        call("POST", "/api/requests/" + request + "/approve", "f0@test.edu", null).expect(204);
        call("POST", "/api/requests/" + request + "/approve", "f0@test.edu", null).expect(409);

        Result mine = call("GET", "/api/rounds/" + round, "s0@test.edu", null).expect(200);
        assertThat(mine.<String>read("$.teams[0].topicTitle")).isEqualTo("Water probes");
        assertThat(mine.<String>read("$.teams[0].supervision.status")).isEqualTo("ACCEPTED");

        // One more idea that nobody answers. It still counts when the teams are formed.
        ask(round, "s1@test.edu", faculty[1], 204);
        call("POST", "/api/rounds/" + round + "/group", BOSS, null).expect(409);
        deadline.endOverdue();
        assertThat(status(round)).isEqualTo("SELECTING");
        addFaculty("f2", 1);
        passDeadline();
        call("POST", "/api/requests/" + call("GET", "/api/requests", "f1@test.edu", null).id("$[0].id")
                + "/approve", "f1@test.edu", null).expect(409);
        deadline.endOverdue();

        Result ended = call("GET", "/api/rounds/" + round, BOSS, null);
        assertThat(ended.<String>read("$.round.status")).isEqualTo("MATCHED");
        assertThat(ended.<List<Object>>read("$.teams")).hasSize(3);
        assertThat(ended.<List<Boolean>>read("$.teams[*].selfChosen")).containsExactly(true, false, false);
        assertThat(ended.<String>read("$.teams[0].supervision.source")).isEqualTo("REQUESTED");
        assertThat(ended.<String>read("$.events[0].actor")).isEqualTo("automatic");
        assertThat(nlp.lastMatch.teams().getFirst().text()).isEqualTo("Water probes. Cheap and small\nsoil");
        assertThat(call("GET", "/api/rounds/" + round + "/my-selection", "s1@test.edu", null)
                .<String>read("$.requests[0].status")).isEqualTo("EXPIRED");

        Result people = call("GET", "/api/rounds/" + round + "/participants", BOSS, null).expect(200);
        assertThat(people.<List<String>>read("$[*].progress")).containsExactly("ASSIGNED",
                "SUPERVISOR_PROPOSED", "SUPERVISOR_PROPOSED", "SUPERVISOR_PROPOSED");
        Result overview = call("GET", "/api/dashboard/overview", BOSS, null).expect(200);
        assertThat(overview.<Integer>read("$.accepted")).isEqualTo(1);
        assertThat(overview.<Integer>read("$.proposed")).isEqualTo(2);
        assertThat(overview.<List<Integer>>read("$.workload[*].teams")).containsExactly(1, 1, 1);
    }

    @Test
    void aStudentAsksOnePersonAtATimeAndNeverTheSameOneAfterARefusal() throws Exception {
        long round = selectingRound("One at a time");
        ask(round, "s0@test.edu", faculty[0], 204);
        call("POST", "/api/rounds/" + round + "/requests", "s0@test.edu",
                Map.of("facultyId", faculty[1])).expect(409);
        call("PUT", "/api/rounds/" + round + "/idea", "s0@test.edu",
                Map.of("title", "Changed", "description", "x")).expect(409);

        long first = call("GET", "/api/requests", "f0@test.edu", null).id("$[0].id");
        call("POST", "/api/requests/" + first + "/withdraw", "s1@test.edu", null).expect(404);
        call("POST", "/api/requests/" + first + "/withdraw", "s0@test.edu", null).expect(204);
        ask(round, "s0@test.edu", faculty[0], 204);
        long second = call("GET", "/api/requests", "f0@test.edu", null).id("$[0].id");
        call("POST", "/api/requests/" + second + "/reject", "f0@test.edu", Map.of("reason", "")).expect(400);
        call("POST", "/api/requests/" + second + "/reject", "f0@test.edu",
                Map.of("reason", "Not my field")).expect(204);

        Result mine = call("GET", "/api/rounds/" + round + "/my-selection", "s0@test.edu", null);
        assertThat(mine.<List<String>>read("$.requests[*].status")).containsExactly("REJECTED", "WITHDRAWN");
        assertThat(mine.<String>read("$.requests[0].reason")).isEqualTo("Not my field");
        Result left = call("GET", "/api/rounds/" + round + "/recommendations", "s0@test.edu", null).expect(200);
        assertThat(left.id("$[0].facultyId")).isEqualTo(faculty[1]);
        assertThat(left.<List<Object>>read("$")).hasSize(1);
        call("POST", "/api/rounds/" + round + "/requests", "s0@test.edu",
                Map.of("facultyId", faculty[0])).expect(409);
    }

    @Test
    void twoApprovalsCannotShareTheLastPlace() throws Exception {
        long round = selectingRound("Last place");
        ask(round, "s0@test.edu", faculty[0], 204);
        ask(round, "s1@test.edu", faculty[0], 204);
        Result incoming = call("GET", "/api/requests", "f0@test.edu", null);
        List<CompletableFuture<Integer>> calls = IntStream.range(0, 2)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> unchecked("POST",
                        "/api/requests/" + incoming.id("$[" + i + "].id") + "/approve", "f0@test.edu", null, null)))
                .toList();
        assertThat(calls.stream().map(CompletableFuture::join)).containsExactlyInAnyOrder(204, 409);
        assertThat(count("team")).isEqualTo(1);
        ask(round, "s2@test.edu", faculty[0], 409);
    }

    @Test
    void nothingIsLostWhenTheNlpServiceIsDownAtTheDeadline() throws Exception {
        long round = selectingRound("Down");
        nlp.loseAStudent = true;
        passDeadline();
        deadline.endOverdue();
        deadline.endOverdue();
        assertThat(status(round)).isEqualTo("SELECTING");
        call("PUT", "/api/rounds/" + round + "/selection", BOSS, tomorrow()).expect(409);
        nlp.loseAStudent = false;
        deadline.endOverdue();
        Result ended = call("GET", "/api/rounds/" + round, BOSS, null);
        assertThat(ended.<String>read("$.round.status")).isEqualTo("MATCHED");
        assertThat(ended.<List<String>>read("$.events[*].action")).containsOnlyOnce("SELECTION_ENDED");
    }

    @Test
    void aCoordinatorCanEndEarlyEvenWithTooFewPlaces() throws Exception {
        long round = selectingRound("Early");
        ask(round, "s0@test.edu", faculty[0], 204);
        call("POST", "/api/requests/" + call("GET", "/api/requests", "f0@test.edu", null).id("$[0].id")
                + "/approve", "f0@test.edu", null).expect(204);
        nlp.ignoreCapacity = true;   // two teams are left for one place, so the check refuses the match
        Result ended = call("POST", "/api/rounds/" + round + "/selection/end", BOSS, null).expect(200);
        assertThat(ended.<String>read("$.round.status")).isEqualTo("GROUPED");
        assertThat(ended.<String>read("$.events[0].action")).isEqualTo("NOT_MATCHED");

        // Forming teams again leaves the arranged project alone, and so does swapping.
        nlp.ignoreCapacity = false;
        Result again = call("POST", "/api/rounds/" + round + "/group", BOSS, null).expect(200);
        assertThat(again.<List<Integer>>read("$.teams[*].number")).containsExactly(1, 2, 3);
        assertThat(again.<String>read("$.teams[0].supervision.status")).isEqualTo("ACCEPTED");
        call("POST", "/api/rounds/" + round + "/swap", BOSS,
                Map.of("firstStudentId", students[0], "secondStudentId", students[1])).expect(409);
        call("PUT", "/api/faculty/" + faculty[1], BOSS, profile("Dr. f1", 2)).expect(200);
        call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(200);
    }

    @Test
    void aRoundWhereEveryoneFoundASupervisorNeedsNoGrouping() throws Exception {
        for (long f : faculty) {
            call("PUT", "/api/faculty/" + f, BOSS, profile("Dr. x", 2)).expect(200);
        }
        long round = selectingRound("All");
        for (int i = 0; i < 4; i++) {
            ask(round, "s" + i + "@test.edu", faculty[i / 2], 204);
            String member = "f" + i / 2 + "@test.edu";
            call("POST", "/api/requests/" + call("GET", "/api/requests", member, null).id("$[0].id")
                    + "/approve", member, null).expect(204);
        }
        assertThat(call("POST", "/api/rounds/" + round + "/selection/end", BOSS, null).expect(200)
                .<String>read("$.round.status")).isEqualTo("MATCHED");
        call("POST", "/api/rounds/" + round + "/activate", BOSS, null).expect(200);
    }

    @Test
    void onlyParticipantsTakePart() throws Exception {
        long round = selectingRound("Private");
        call("POST", "/api/students", BOSS, Map.of("name", "New", "email", "new@test.edu",
                "interests", "x", "skills", List.of(), "password", "password")).expect(201);
        call("PUT", "/api/rounds/" + round + "/idea", "new@test.edu",
                Map.of("title", "x", "description", "y")).expect(404);
        call("GET", "/api/rounds/" + round + "/my-selection", "new@test.edu", null).expect(404);
        call("GET", "/api/rounds/" + round + "/participants", "s0@test.edu", null).expect(403);
        call("GET", "/api/requests", "s0@test.edu", null).expect(403);
        call("GET", "/api/dashboard/overview", "f0@test.edu", null).expect(403);
        call("PUT", "/api/rounds/" + round + "/selection", BOSS,
                Map.of("deadline", Instant.now().minusSeconds(5))).expect(400);
    }

    @Test
    void supervisorsEditTheirOwnProfile() throws Exception {
        Result saved = call("PUT", "/api/profile", "f0@test.edu", profile("Dr. New", 4)).expect(200);
        assertThat(saved.<String>read("$.orcid")).isEqualTo("0000-0002-1825-0097");
        assertThat(call("GET", "/api/profile", "f0@test.edu", null).<Integer>read("$.capacity")).isEqualTo(4);
        call("PUT", "/api/profile", "s0@test.edu", profile("Me", 4)).expect(403);
        call("PUT", "/api/faculty/" + faculty[1], "f0@test.edu", profile("Me", 4)).expect(403);
        call("PUT", "/api/profile", "f0@test.edu", Map.of("name", "A", "department", "B", "expertise", "C",
                "capacity", 1, "orcid", "12")).expect(400);
        assertThat(call("POST", "/api/faculty/expertise", "f0@test.edu", Map.of("titles", List.of("A title")))
                .expect(200).<List<String>>read("$.expertise")).containsExactly("soil");
        Result student = call("PUT", "/api/students/" + students[0], BOSS, Map.of("name", "Renamed",
                "interests", "water", "skills", List.of("sql"))).expect(200);
        assertThat(student.<List<String>>read("$.skills")).containsExactly("sql");
    }

    @Test
    void aReportCanBeUploadedAndDownloaded() throws Exception {
        long round = activeRound("Upload");
        long team = call("GET", "/api/rounds/" + round, BOSS, null).id("$.teams[0].id");
        nlp.documentText = "Too short";
        upload(team, "s0@test.edu").expect(409);
        nlp.documentText = REPORT;
        upload(team, "s2@test.edu").expect(404);
        long report = upload(team, "s0@test.edu").expect(201).id("$.id");
        Result seen = call("GET", "/api/teams/" + team + "/reports", "f0@test.edu", null);
        assertThat(seen.<String>read("$[0].fileName")).isEqualTo("report é.pdf");
        assertThat(seen.<String>read("$[0].content")).isEqualTo(REPORT);

        var file = mvc.perform(MockMvcRequestBuilders.get("/api/reports/" + report + "/file")
                .with(httpBasic("f0@test.edu", "password"))).andReturn().getResponse();
        assertThat(file.getContentAsByteArray()).isEqualTo(FILE);
        assertThat(file.getContentType()).isEqualTo(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        assertThat(file.getHeader("Content-Disposition")).startsWith("attachment;");
        call("GET", "/api/reports/" + report + "/file", "s2@test.edu", null).expect(404);
    }

    // --- helpers

    static final byte[] FILE = {1, 2, 3, -1};

    Result upload(long team, String student) throws Exception {
        MockHttpServletResponse response = mvc.perform(MockMvcRequestBuilders
                .multipart("/api/teams/" + team + "/reports/file")
                .file(new MockMultipartFile("file", "report é.pdf", "application/pdf", FILE))
                .with(httpBasic(student, "password"))).andReturn().getResponse();
        return new Result(response.getStatus(), response.getContentAsString());
    }

    static Map<String, Object> profile(String name, int capacity) {
        return Map.of("name", name, "department", "CSE", "expertise", "soil, water", "capacity", capacity,
                "orcid", "0000-0002-1825-0097", "scopusId", "57200000000");
    }

    static Map<String, Object> tomorrow() {
        return Map.of("deadline", Instant.now().plus(Duration.ofDays(1)));
    }

    long selectingRound(String name) throws Exception {
        long round = newRound(name);
        assertThat(call("PUT", "/api/rounds/" + round + "/selection", BOSS, tomorrow()).expect(200)
                .<String>read("$.round.status")).isEqualTo("SELECTING");
        return round;
    }

    /** Describes an idea, looks at the suggestions, and asks one of the supervisors. */
    void ask(long round, String student, long supervisor, int expected) throws Exception {
        call("PUT", "/api/rounds/" + round + "/idea", student,
                Map.of("title", "Water probes", "description", "Cheap and small")).expect(204);
        call("GET", "/api/rounds/" + round + "/recommendations", student, null).expect(200);
        call("POST", "/api/rounds/" + round + "/requests", student, Map.of("facultyId", supervisor))
                .expect(expected);
    }

    void passDeadline() {
        db.sql("update allocation_round set selection_deadline = now() - interval '1 second'").update();
    }

    String status(long round) throws Exception {
        return call("GET", "/api/rounds/" + round, BOSS, null).read("$.round.status");
    }
}
