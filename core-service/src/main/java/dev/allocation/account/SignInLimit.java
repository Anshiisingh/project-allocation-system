package dev.allocation.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Slows down password guessing. Failures are counted for each address together with the email it
 * tried, so that a stranger cannot lock someone else out, and for each address alone, so that trying
 * one password on many accounts is limited too. A blocked request never reaches the slow password
 * check.
 */
class SignInLimit extends OncePerRequestFilter {

    static final int PER_ACCOUNT = 10;
    static final int PER_ADDRESS = 100;   // a whole campus can share one address
    static final Duration WINDOW = Duration.ofMinutes(5);
    private static final int MAX_ENTRIES = 50_000;

    private record Failures(int count, Instant until) {
    }

    private final Map<String, Failures> failures = new ConcurrentHashMap<>();
    private final Clock clock;

    SignInLimit(Clock clock) {
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String email = emailIn(request.getHeader(HttpHeaders.AUTHORIZATION));
        if (email == null) {
            chain.doFilter(request, response);
            return;
        }
        String address = request.getRemoteAddr();
        String account = address + " " + email;
        if (count(account) >= PER_ACCOUNT || count(address) >= PER_ADDRESS) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(WINDOW.toSeconds()));
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("{\"status\":429,\"detail\":\"Too many wrong passwords. "
                    + "Please wait five minutes and try again.\"}");
            return;
        }
        chain.doFilter(request, response);
        if (response.getStatus() == HttpStatus.UNAUTHORIZED.value()) {
            add(account);
            add(address);
        } else {
            failures.remove(account);
        }
    }

    private int count(String key) {
        Failures found = failures.get(key);
        return found == null || found.until().isBefore(clock.instant()) ? 0 : found.count();
    }

    private void add(String key) {
        Instant now = clock.instant();
        if (failures.size() >= MAX_ENTRIES) {
            failures.values().removeIf(f -> f.until().isBefore(now));
        }
        failures.compute(key, (k, old) -> old == null || old.until().isBefore(now)
                ? new Failures(1, now.plus(WINDOW)) : new Failures(old.count() + 1, old.until()));
    }

    /** The name part of a Basic header, or null if there is none. */
    private static String emailIn(String header) {
        if (header == null || !header.regionMatches(true, 0, "Basic ", 0, 6)) {
            return null;
        }
        try {
            String plain = new String(Base64.getDecoder().decode(header.substring(6).trim()),
                    StandardCharsets.UTF_8);
            int colon = plain.indexOf(':');
            if (colon < 0) {
                return null;
            }
            String email = plain.substring(0, colon).toLowerCase(Locale.ROOT);
            return email.length() > 320 ? email.substring(0, 320) : email;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
