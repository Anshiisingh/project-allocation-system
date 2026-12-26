package dev.allocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Passwords: guessing them is slowed down, and people can replace the one they were given. */
class AccountTests extends ApiTest {

    /** Each test uses its own addresses, because failures are remembered for minutes. */
    int me(String email, String password, String address) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/api/me").with(httpBasic(email, password))
                .with(r -> {
                    r.setRemoteAddr(address);
                    return r;
                })).andReturn().getResponse().getStatus();
    }

    @Test
    void guessingOnePasswordIsStoppedWithoutLockingTheOwnerOut() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(me("s0@test.edu", "guess" + i, "10.1.0.1")).isEqualTo(401);
        }
        assertThat(me("s0@test.edu", "guess", "10.1.0.1")).isEqualTo(429);
        assertThat(me("S0@TEST.edu", "password", "10.1.0.1")).isEqualTo(429);
        assertThat(me("s0@test.edu", "password", "10.1.0.2")).isEqualTo(200);
        assertThat(me("s1@test.edu", "password", "10.1.0.1")).isEqualTo(200);
    }

    @Test
    void tryingManyAccountsFromOneAddressIsStopped() throws Exception {
        for (int i = 0; i < 100; i++) {
            assertThat(me("nobody" + i + "@test.edu", "password", "10.2.0.1")).isEqualTo(401);
        }
        assertThat(me("nobody@test.edu", "password", "10.2.0.1")).isEqualTo(429);
    }

    @Test
    void aFewTyposAreForgottenAfterTheRightPassword() throws Exception {
        for (int round = 0; round < 3; round++) {
            for (int i = 0; i < 9; i++) {
                assertThat(me("s0@test.edu", "typo", "10.3.0.1")).isEqualTo(401);
            }
            assertThat(me("s0@test.edu", "password", "10.3.0.1")).isEqualTo(200);
        }
    }

    @Test
    void peopleCanChangeTheirOwnPassword() throws Exception {
        String path = "/api/me/password";
        call("PUT", path, null, Map.of("current", "password", "next", "a longer one")).expect(401);
        call("PUT", path, "s0@test.edu", Map.of("current", "password", "next", "short")).expect(400);
        call("PUT", path, "s0@test.edu", Map.of("current", "wrong", "next", "a longer one")).expect(409);
        call("PUT", path, "s0@test.edu", Map.of("current", "password", "next", "ü".repeat(40))).expect(409);
        call("PUT", path, "s0@test.edu", Map.of("current", "password", "next", "a longer one")).expect(204);
        assertThat(me("s0@test.edu", "password", "10.4.0.1")).isEqualTo(401);
        assertThat(me("s0@test.edu", "a longer one", "10.4.0.1")).isEqualTo(200);
        assertThat(me("s1@test.edu", "password", "10.4.0.1")).isEqualTo(200);
    }

    @Test
    void aBrokenHeaderIsNotACrash() throws Exception {
        for (String header : new String[] {"Basic !!!", "Basic ", "Basic bm9jb2xvbg==", "Bearer x"}) {
            assertThat(mvc.perform(MockMvcRequestBuilders.get("/api/me").accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", header)).andReturn().getResponse().getStatus()).isEqualTo(401);
        }
    }
}
