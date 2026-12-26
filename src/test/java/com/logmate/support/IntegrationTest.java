package com.logmate.support;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.util.ObjectUtils;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

/**
 * Base class for tests that need the whole app plus a real database.
 *
 * - @SpringBootTest starts the full application context (all beans, Flyway, MCP server).
 * - @AutoConfigureMockMvc gives us MockMvc: we "call" endpoints in memory, no network.
 * - The Testcontainers config supplies a throwaway PostgreSQL.
 * - Spring caches this context, so the app (and Postgres) start only once for all tests.
 *
 * Every test starts from empty tables (see cleanDatabase), so tests can't affect
 * each other, whatever order they run in.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
public abstract class IntegrationTest {

    /** The user that most tests work as. Set by createOwner(). */
    protected long ownerId;

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        // TRUNCATE empties the tables; RESTART IDENTITY resets ids to 1; CASCADE handles the foreign key.
        jdbc.execute("TRUNCATE entries, users, spring_session, oauth2_authorization RESTART IDENTITY CASCADE");
    }

    /** Tests that call the MCP tools directly log in on this thread, so undo that for the next test. */
    @AfterEach
    void logOut() {
        SecurityContextHolder.clearContext();
    }

    protected long createOwner() {
        ownerId = createUser("Anmol");
        return ownerId;
    }

    /** Inserts a user directly in SQL, so tests don't need a Google login. */
    protected long createUser(String name) {
        return jdbc.queryForObject("INSERT INTO users (name, headline) VALUES (?, 'Tester') RETURNING id",
                Long.class, name);
    }

    /** For MockMvc requests: "this request comes from the browser of a logged-in user". */
    protected static RequestPostProcessor as(long userId) {
        return request -> csrfToken().postProcessRequest(user(String.valueOf(userId)).postProcessRequest(request));
    }

    /**
     * Proves that a write comes from our own page: the same token as a cookie and as a header.
     *
     * Spring's ready-made csrf() is not used, because it replaces the app's token store for all
     * later tests with one that starts a session for every visitor.
     */
    protected static RequestPostProcessor csrfToken() {
        return request -> {
            Cookie token = new Cookie("XSRF-TOKEN", "test-csrf-token");
            request.setCookies(ObjectUtils.addObjectToArray(request.getCookies(), token));
            request.addHeader("X-XSRF-TOKEN", token.getValue());
            return request;
        };
    }

    protected RequestPostProcessor owner() {
        return as(ownerId);
    }

    /** For direct calls to the MCP tools, which don't go through a request. */
    protected static void logInOnThisThread(long userId) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(String.valueOf(userId), null, List.of()));
    }
}
