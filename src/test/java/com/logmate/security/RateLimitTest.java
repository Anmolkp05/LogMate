package com.logmate.security;

import com.logmate.support.FakeClaude;
import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Checks that the limits are connected to the right requests. CallCounterTest checks the counting.
 *
 * The counts stay between tests, so every test uses its own IP address or user. A new minute may
 * start in the middle of a test, so a test knocks up to twice the limit before it expects a 429.
 */
@TestPropertySource(properties = {
        "logmate.limits.sign-ins-per-minute=10",
        "logmate.limits.claude-calls-per-minute=5",
        "logmate.limits.client-ip-header=CF-Connecting-IP"})
class RateLimitTest extends IntegrationTest {

    @Test
    void tooManySignInsFromOneAddressAreRefused() throws Exception {
        MockHttpServletResponse refused = knockUntilRefused(10, () -> googleSignIn("203.0.113.1"));

        assertThat(refused.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("60");
        assertThat(refused.getContentAsString()).contains("Wait a minute");
        assertThat(answer(googleSignIn("203.0.113.2")).getStatus()).isEqualTo(302);   // someone else still can
    }

    @Test
    void tokenRequestsAndClaudesSignInAreLimitedToo() throws Exception {
        knockUntilRefused(10, () -> post("/oauth2/token").param("refresh_token", "a guess")
                .header("CF-Connecting-IP", "203.0.113.3"));
        knockUntilRefused(10, () -> get("/oauth2/authorize").header("CF-Connecting-IP", "203.0.113.4"));
    }

    @Test
    void aFakeForwardedAddressDoesNotHelp() throws Exception {
        int[] n = {0};
        knockUntilRefused(10, () -> googleSignIn("203.0.113.5")
                .header("X-Forwarded-For", "198.51.100." + n[0]++));
    }

    @Test
    void withoutTheHeaderTheAddressOfTheConnectionCounts() throws Exception {
        knockUntilRefused(10, () -> get("/oauth2/authorization/google").with(request -> {
            request.setRemoteAddr("203.0.113.6");
            return request;
        }));
    }

    @Test
    void theHealthCheckIsNeverLimited() throws Exception {
        for (int i = 0; i < 25; i++) {
            assertThat(answer(get("/actuator/health/liveness")).getStatus()).isEqualTo(200);
        }
    }

    @Test
    void onePersonsBusyClaudeDoesNotSlowDownAnother() throws Exception {
        String riya = new FakeClaude(mvc).connect(createUser("Riya")).access();
        String arjun = new FakeClaude(mvc).connect(createUser("Arjun")).access();

        assertThat(knockUntilRefused(5, () -> listTools(riya)).getContentAsString()).contains("Wait a minute");
        assertThat(answer(listTools(arjun)).getStatus()).isEqualTo(200);
    }

    @Test
    void callsWithoutAValidTokenStayA401() throws Exception {
        for (int i = 0; i < 15; i++) {
            assertThat(answer(listTools("not-a-token")).getStatus()).isEqualTo(401);
        }
    }

    // ---------- helpers ----------

    /** The first request must pass, and a 429 must come before twice the limit is used up. */
    private MockHttpServletResponse knockUntilRefused(int limit, Supplier<MockHttpServletRequestBuilder> request)
            throws Exception {
        assertThat(answer(request.get()).getStatus()).isNotEqualTo(429);
        for (int i = 0; i < 2 * limit; i++) {
            MockHttpServletResponse response = answer(request.get());
            if (response.getStatus() == 429) {
                return response;
            }
        }
        throw new AssertionError("Never refused");
    }

    private static MockHttpServletRequestBuilder googleSignIn(String ip) {
        return get("/oauth2/authorization/google").header("CF-Connecting-IP", ip);
    }

    private static MockHttpServletRequestBuilder listTools(String token) {
        return post("/mcp").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}");
    }

    private MockHttpServletResponse answer(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }
}
