package dev.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** The whole service over HTTP on a real PostgreSQL. Only the NLP service is replaced. */
@SpringBootTest(properties = {"bootstrap.coordinator-email=boss@test.edu",
        "bootstrap.coordinator-password=password"})
@AutoConfigureMockMvc
@Import({FakeNlp.Config.class, LifecycleTests.Database.class})
class LifecycleTests {

    @TestConfiguration(proxyBeanMethods = false)
    static class Database {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:17-alpine");
        }

        /** The real one is slow by design, and every request in these tests signs in. */
        @Bean
        @Primary
        PasswordEncoder cheapEncoder() {
            return new BCryptPasswordEncoder(4);
        }
    }

    record Result(int status, String body) {
        <T> T read(String path) {
            return JsonPath.read(body, path);
        }

        long id(String path) {
            return ((Number) read(path)).longValue();
        }

        Result expect(int expected) {
            assertThat(status).as(body).isEqualTo(expected);
            return this;
        }
    }

    static final String BOSS = "boss@test.edu";
    static final String REPORT = "We built a soil sensor and measured moisture in two fields for a week.";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;
    @Autowired JsonMapper json;
    @Autowired FakeNlp nlp;
    @Autowired ApplicationEventPublisher events;
    @Autowired ConfigurableApplicationContext context;

    long[] students;
    long[] faculty;

    @BeforeEach
    void fourStudentsAndTwoSupervisors() throws Exception {
        nlp.reset();
        for (String table : List.of("team", "allocation_round", "account where role <> 'COORDINATOR'",
                "student", "faculty")) {
            db.sql("delete from " + table).update();
        }
        students = new long[4];
        for (int i = 0; i < 4; i++) {
            students[i] = call("POST", "/api/students", BOSS, Map.of("name", "Student " + i,
                    "email", "s" + i + "@test.edu", "interests", "soil", "skills", List.of("java"),
                    "password", "password")).expect(201).id("$.id");
        }
        faculty = new long[] {addFaculty("f0", 1), addFaculty("f1", 1)};
    }

    @Test
    void aRoundRunsFromEnrolmentToClose() throws Exception {
        long round = newRound("Full");
        call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(409);
        Result grouped = call("POST", "/api/rounds/" + round + "/group", BOSS, null).expect(200);
        assertThat(grouped.<String>read("$.round.status")).isEqualTo("GROUPED");
        long team1 = grouped.id("$.teams[0].id");
        long team2 = grouped.id("$.teams[1].id");

        call("PUT", "/api/teams/" + team1 + "/topic", "s0@test.edu",
                Map.of("title", "Soil sensor", "description", "Cheap probes")).expect(204);
        call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(200);
        assertThat(nlp.lastMatch.teams().getFirst().text()).isEqualTo("Soil sensor. Cheap probes");
        assertThat(nlp.lastMatch.teams().getLast().text()).isEqualTo("soil\nsoil");
        call("PUT", "/api/teams/" + team1 + "/topic", "s0@test.edu",
                Map.of("title", "Too late", "description", "x")).expect(409);

        call("POST", "/api/rounds/" + round + "/activate", BOSS, null).expect(409);
        answer("f0@test.edu", round, true);
        answer("f1@test.edu", round, true);
        call("POST", "/api/teams/" + team1 + "/reports", "s0@test.edu", Map.of("content", REPORT)).expect(409);
        call("POST", "/api/rounds/" + round + "/activate", BOSS, null).expect(200);

        for (String stage : List.of("PROPOSAL", "MIDTERM", "FINAL")) {
            call("POST", "/api/rounds/" + round + "/close", BOSS, null).expect(409);
            submitAndApprove(team1, "s0@test.edu", "f0@test.edu", stage);
            submitAndApprove(team2, "s2@test.edu", "f1@test.edu", stage);
        }
        call("POST", "/api/teams/" + team1 + "/reports", "s0@test.edu", Map.of("content", REPORT)).expect(409);
        Result closed = call("POST", "/api/rounds/" + round + "/close", BOSS, null).expect(200);
        assertThat(closed.<String>read("$.round.status")).isEqualTo("CLOSED");
        assertThat(closed.<List<String>>read("$.events[*].action")).hasSize(20)
                .startsWith("CLOSED").endsWith("CREATED");
    }

    @Test
    void aDeclinedTeamIsMatchedAgainWithSomeoneElse() throws Exception {
        long third = addFaculty("f2", 1);
        long round = matchedRound("Decline");
        answer("f0@test.edu", round, false);
        Result again = call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(200);
        assertThat(nlp.lastMatch.teams()).hasSize(1);
        assertThat(nlp.lastMatch.exclusions()).hasSize(1);
        assertThat(again.id("$.teams[0].supervision.facultyId")).isEqualTo(third);
        assertThat(again.<String>read("$.teams[0].refusals[0].reason")).isEqualTo("Too busy");
        call("PUT", "/api/teams/" + again.id("$.teams[0].id") + "/supervisor", BOSS,
                Map.of("facultyId", faculty[0], "reason", "please")).expect(409);
    }

    @Test
    void aCoordinatorCanOverrideButNotOverbook() throws Exception {
        long third = addFaculty("f2", 1);
        long round = matchedRound("Override");
        long team = call("GET", "/api/rounds/" + round, BOSS, null).id("$.teams[0].id");
        call("PUT", "/api/teams/" + team + "/supervisor", BOSS,
                Map.of("facultyId", faculty[1], "reason", "x")).expect(409);
        call("PUT", "/api/teams/" + team + "/supervisor", BOSS,
                Map.of("facultyId", third, "reason", "Asked for it")).expect(204);
        Result now = call("GET", "/api/rounds/" + round, BOSS, null);
        assertThat(now.id("$.teams[0].supervision.facultyId")).isEqualTo(third);
        assertThat(now.<String>read("$.teams[0].supervision.source")).isEqualTo("MANUAL");
    }

    @Test
    void capacityIsSharedBetweenOpenRounds() throws Exception {
        matchedRound("First");
        long second = newRound("Second");
        call("POST", "/api/rounds/" + second + "/group", BOSS, null).expect(200);
        nlp.ignoreCapacity = true;
        call("POST", "/api/rounds/" + second + "/match", BOSS, null).expect(409);
        assertThat(nlp.lastMatch.faculty()).allMatch(f -> f.capacity() == 0);
    }

    @Test
    void wrongAnswersFromTheNlpServiceAreNotSaved() throws Exception {
        long round = newRound("Bad");
        nlp.loseAStudent = true;
        call("POST", "/api/rounds/" + round + "/group", BOSS, null).expect(409);
        Result after = call("GET", "/api/rounds/" + round, BOSS, null);
        assertThat(after.<String>read("$.round.status")).isEqualTo("DRAFT");

        nlp.loseAStudent = false;
        call("POST", "/api/rounds/" + round + "/group", BOSS, null).expect(200);
        nlp.ignoreCapacity = true;
        call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(409);
        assertThat(count("supervision")).isZero();
    }

    @Test
    void aChangeMadeDuringMatchingIsNotOverwritten() throws Exception {
        long third = addFaculty("f2", 1);
        long round = newRound("Race");
        long team = call("POST", "/api/rounds/" + round + "/group", BOSS, null).id("$.teams[0].id");
        nlp.duringMatch = () -> unchecked("PUT", "/api/teams/" + team + "/supervisor",
                Map.of("facultyId", third, "reason", "first"), 204);
        call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(409);
        assertThat(count("supervision")).isEqualTo(1);
    }

    @Test
    void twoCoordinatorsCannotOverbookOnePersonAtTheSameTime() throws Exception {
        long round = newRound("Parallel");
        Result teams = call("POST", "/api/rounds/" + round + "/group", BOSS, null);
        List<CompletableFuture<Integer>> calls = IntStream.range(0, 2)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> unchecked("PUT",
                        "/api/teams/" + teams.id("$.teams[" + i + "].id") + "/supervisor",
                        Map.of("facultyId", faculty[0], "reason", "x"), null)))
                .toList();
        assertThat(calls.stream().map(CompletableFuture::join)).containsExactlyInAnyOrder(204, 409);
    }

    @Test
    void swappingKeepsTeamsConsistent() throws Exception {
        long round = newRound("Swap");
        call("POST", "/api/rounds/" + round + "/group", BOSS, null);
        call("POST", "/api/rounds/" + round + "/swap", BOSS,
                Map.of("firstStudentId", students[0], "secondStudentId", students[1])).expect(409);
        Result swapped = call("POST", "/api/rounds/" + round + "/swap", BOSS,
                Map.of("firstStudentId", students[0], "secondStudentId", students[2])).expect(200);
        assertThat(swapped.<List<Integer>>read("$.teams[0].members[*].id"))
                .containsExactlyInAnyOrder((int) students[1], (int) students[2]);
        assertThat(swapped.<Object>read("$.teams[0].cohesion")).isNull();
    }

    @Test
    void peopleOnlySeeTheirOwnTeam() throws Exception {
        long round = matchedRound("Private");
        Result all = call("GET", "/api/rounds/" + round, BOSS, null);
        long team2 = all.id("$.teams[1].id");
        long proposal2 = all.id("$.teams[1].supervision.id");

        Result mine = call("GET", "/api/rounds/" + round, "s0@test.edu", null).expect(200);
        assertThat(mine.<List<Object>>read("$.teams")).hasSize(1);
        assertThat(mine.<Object>read("$.teams[0].supervision.score")).isNull();
        assertThat(mine.<List<Object>>read("$.events")).isEmpty();
        assertThat(call("GET", "/api/rounds/" + round, "f0@test.edu", null)
                .<List<Object>>read("$.teams")).hasSize(1);

        call("GET", "/api/teams/" + team2 + "/reports", "s0@test.edu", null).expect(404);
        call("PUT", "/api/teams/" + team2 + "/topic", "s0@test.edu",
                Map.of("title", "x", "description", "y")).expect(404);
        call("POST", "/api/supervisions/" + proposal2 + "/accept", "f0@test.edu", null).expect(404);
        call("POST", "/api/rounds/" + round + "/match", "f0@test.edu", null).expect(403);
        call("GET", "/api/students", "s0@test.edu", null).expect(403);
        call("GET", "/api/rounds", null, null).expect(401);

        long outsider = call("POST", "/api/students", BOSS, Map.of("name", "New", "email", "new@test.edu",
                "interests", "x", "skills", List.of(), "password", "password")).id("$.id");
        assertThat(outsider).isPositive();
        call("GET", "/api/rounds/" + round, "new@test.edu", null).expect(404);
    }

    @Test
    void aFailedSummaryDoesNotLoseTheReportAndCanBeRetried() throws Exception {
        long round = activeRound("Summary");
        long team = call("GET", "/api/rounds/" + round, BOSS, null).id("$.teams[0].id");
        nlp.summariesDown = true;
        long report = call("POST", "/api/teams/" + team + "/reports", "s0@test.edu",
                Map.of("content", REPORT)).expect(201).id("$.id");
        await(() -> summaryStatus(team).equals("FAILED"));
        nlp.summariesDown = false;
        call("POST", "/api/reports/" + report + "/summary", "f0@test.edu", null).expect(202);
        await(() -> summaryStatus(team).equals("READY"));

        // As if the service had stopped halfway: the next start picks it up.
        db.sql("update report set summary_status = 'PENDING'").update();
        events.publishEvent(new ApplicationReadyEvent(new SpringApplication(), new String[0], context,
                Duration.ZERO));
        await(() -> summaryStatus(team).equals("READY"));
        Result reports = call("GET", "/api/teams/" + team + "/reports", "f0@test.edu", null);
        assertThat(reports.<String>read("$[0].summarySentences[0].unsupportedNumbers")).isEqualTo("42");

        call("POST", "/api/teams/" + team + "/reports", "s0@test.edu", Map.of("content", REPORT)).expect(409);
        call("POST", "/api/reports/" + report + "/review", "f0@test.edu", Map.of("approved", false)).expect(400);
        call("POST", "/api/reports/" + report + "/review", "f0@test.edu",
                Map.of("approved", false, "comment", "Add results")).expect(200);
        Result second = call("POST", "/api/teams/" + team + "/reports", "s0@test.edu",
                Map.of("content", REPORT)).expect(201);
        assertThat(second.<String>read("$.stage")).isEqualTo("PROPOSAL");
    }

    @Test
    void panelsMarkFinalReportsIndependently() throws Exception {
        long round = activeRound("Panels");
        Result active = call("GET", "/api/rounds/" + round, BOSS, null);
        long team1 = active.id("$.teams[0].id");
        long team2 = active.id("$.teams[1].id");

        nlp.panelOfSupervisors = true;
        call("POST", "/api/rounds/" + round + "/panels", BOSS, Map.of("size", 1)).expect(409);
        nlp.panelOfSupervisors = false;
        call("POST", "/api/rounds/" + round + "/panels", "f0@test.edu", Map.of("size", 1)).expect(403);
        call("POST", "/api/rounds/" + round + "/panels", BOSS, Map.of("size", 2)).expect(409);
        call("POST", "/api/rounds/" + round + "/panels", BOSS, Map.of("size", 1)).expect(200);
        Result formed = call("POST", "/api/rounds/" + round + "/panels", BOSS, Map.of("size", 1)).expect(200);
        assertThat(count("evaluation")).isEqualTo(2);
        assertThat(formed.<String>read("$.teams[0].evaluations[0].facultyName")).isEqualTo("Dr. f1");
        long evaluation1 = formed.id("$.teams[0].evaluations[0].id");
        long evaluation2 = formed.id("$.teams[1].evaluations[0].id");

        // An evaluator may read the team's reports, but not review them.
        assertThat(call("GET", "/api/rounds/" + round, "f1@test.edu", null)
                .<List<Object>>read("$.teams")).hasSize(2);
        long report = call("POST", "/api/teams/" + team1 + "/reports", "s0@test.edu",
                Map.of("content", REPORT)).id("$.id");
        call("GET", "/api/teams/" + team1 + "/reports", "f1@test.edu", null).expect(200);
        call("POST", "/api/reports/" + report + "/review", "f1@test.edu", Map.of("approved", true)).expect(404);

        Map<String, Object> mark = Map.of("mark", 80, "comment", "Solid");
        call("POST", "/api/evaluations/" + evaluation1, "f1@test.edu", mark).expect(409);
        call("POST", "/api/reports/" + report + "/review", "f0@test.edu", Map.of("approved", true)).expect(200);
        for (String stage : List.of("MIDTERM", "FINAL")) {
            submitAndApprove(team1, "s0@test.edu", "f0@test.edu", stage);
        }
        for (String stage : List.of("PROPOSAL", "MIDTERM", "FINAL")) {
            submitAndApprove(team2, "s2@test.edu", "f1@test.edu", stage);
        }
        call("POST", "/api/evaluations/" + evaluation1, "f0@test.edu", mark).expect(404);
        call("POST", "/api/evaluations/" + evaluation1, "f1@test.edu",
                Map.of("mark", 101, "comment", "x")).expect(400);
        call("POST", "/api/evaluations/" + evaluation1, "f1@test.edu", mark).expect(204);
        call("POST", "/api/rounds/" + round + "/panels", BOSS, Map.of("size", 1)).expect(409);
        call("POST", "/api/rounds/" + round + "/close", BOSS, null).expect(409);

        // The supervisor and the students cannot see the mark yet.
        assertThat(call("GET", "/api/rounds/" + round, "f0@test.edu", null)
                .<List<Object>>read("$.teams[0].evaluations")).isEmpty();
        assertThat(call("GET", "/api/rounds/" + round, "s0@test.edu", null)
                .<List<Object>>read("$.teams[0].evaluations")).isEmpty();
        call("POST", "/api/evaluations/" + evaluation2, "f0@test.edu", mark).expect(204);
        call("POST", "/api/rounds/" + round + "/close", BOSS, null).expect(200);
        assertThat(call("GET", "/api/rounds/" + round, "s0@test.edu", null)
                .<List<Integer>>read("$.teams[0].evaluations[*].mark")).containsExactly(80);
    }

    @Test
    void onlyCoordinatorsLookUpExpertise() throws Exception {
        String path = "/api/faculty/expertise?orcid=0000-0002-1825-0097";
        call("GET", path, "f0@test.edu", null).expect(403);
        assertThat(call("GET", path, BOSS, null).expect(200).<List<String>>read("$.expertise"))
                .containsExactly("soil");
    }

    @Test
    void badInputIsRejected() throws Exception {
        call("POST", "/api/rounds", BOSS, Map.of("name", "", "teamSize", 1, "skillWeight", 0)).expect(400);
        newRound("Taken");
        call("POST", "/api/rounds", BOSS, Map.of("name", "Taken", "teamSize", 2, "skillWeight", 0)).expect(409);
    }

    // --- helpers

    long addFaculty(String login, int capacity) throws Exception {
        return call("POST", "/api/faculty", BOSS, Map.of("name", "Dr. " + login, "email",
                login + "@test.edu", "department", "CSE", "expertise", "soil", "capacity", capacity,
                "password", "password")).expect(201).id("$.id");
    }

    long newRound(String name) throws Exception {
        return call("POST", "/api/rounds", BOSS, Map.of("name", name, "teamSize", 2, "skillWeight", 0.15,
                "studentIds", Stream.of(students[0], students[1], students[2], students[3]).toList()))
                .expect(201).id("$.round.id");
    }

    long matchedRound(String name) throws Exception {
        long round = newRound(name);
        call("POST", "/api/rounds/" + round + "/group", BOSS, null).expect(200);
        call("POST", "/api/rounds/" + round + "/match", BOSS, null).expect(200);
        return round;
    }

    long activeRound(String name) throws Exception {
        long round = matchedRound(name);
        answer("f0@test.edu", round, true);
        answer("f1@test.edu", round, true);
        call("POST", "/api/rounds/" + round + "/activate", BOSS, null).expect(200);
        return round;
    }

    void answer(String who, long round, boolean accept) throws Exception {
        long id = call("GET", "/api/rounds/" + round, who, null).expect(200).id("$.teams[0].supervision.id");
        call("POST", "/api/supervisions/" + id + (accept ? "/accept" : "/decline"), who,
                accept ? null : Map.of("reason", "Too busy")).expect(204);
        call("POST", "/api/supervisions/" + id + "/accept", who, null).expect(409);
    }

    void submitAndApprove(long team, String student, String supervisor, String stage) throws Exception {
        Result report = call("POST", "/api/teams/" + team + "/reports", student,
                Map.of("content", REPORT)).expect(201);
        assertThat(report.<String>read("$.stage")).isEqualTo(stage);
        call("POST", "/api/reports/" + report.id("$.id") + "/review", supervisor,
                Map.of("approved", true)).expect(200);
    }

    String summaryStatus(long team) {
        return db.sql("select summary_status from report where team_id = ? order by id desc limit 1")
                .param(team).query(String.class).single();
    }

    long count(String table) {
        return db.sql("select count(*) from " + table).query(Long.class).single();
    }

    static void await(BooleanSupplier done) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (!done.getAsBoolean()) {
            assertThat(Instant.now()).isBefore(deadline);
            Thread.sleep(20);
        }
    }

    int unchecked(String method, String path, Object body, Integer expected) {
        try {
            Result result = call(method, path, BOSS, body);
            if (expected != null) {
                result.expect(expected);
            }
            return result.status();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Result call(String method, String path, String user, Object body) throws Exception {
        var request = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path);
        if (user != null) {
            request.with(httpBasic(user, "password"));
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
        return new Result(response.getStatus(), response.getContentAsString());
    }
}
