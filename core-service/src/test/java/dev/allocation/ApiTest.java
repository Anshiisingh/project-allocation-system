package dev.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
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
@Import({FakeNlp.Config.class, ApiTest.Database.class})
abstract class ApiTest {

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
        return unchecked(method, path, BOSS, body, expected);
    }

    int unchecked(String method, String path, String user, Object body, Integer expected) {
        try {
            Result result = call(method, path, user, body);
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
