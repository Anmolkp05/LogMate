package com.logmate.oauth;

import com.logmate.support.FakeClaude;
import com.logmate.support.FakeClaude.Tokens;
import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** How a person connects their Claude, and every way we could think of to cheat. */
class ConnectClaudeTest extends IntegrationTest {

    private static final String MAKE_CONNECTIONS_EXPIRE = """
            UPDATE oauth2_authorization SET refresh_token_issued_at = now() - INTERVAL '30 days',
                                            refresh_token_expires_at = now() - INTERVAL '1 second'""";

    @Autowired
    ClaudeConnections connections;

    @Autowired
    JwtDecoder decoder;

    private long riya;
    private long arjun;
    private FakeClaude claude;

    @BeforeEach
    void twoPeople() {
        riya = createUser("Riya");
        arjun = createUser("Arjun");
        claude = new FakeClaude(mvc);
    }

    // ---------- step 1: Claude finds out how to sign in ----------

    @Test
    void theRefusalTellsClaudeWhereToLook() throws Exception {
        mvc.perform(post("/mcp").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", containsString(
                        "resource_metadata=\"http://localhost:8080/.well-known/oauth-protected-resource/mcp\"")));

        for (String path : new String[]{"/.well-known/oauth-protected-resource/mcp", "/.well-known/oauth-protected-resource"}) {
            mvc.perform(get(path)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.resource").value("http://localhost:8080/mcp"))
                    .andExpect(jsonPath("$.authorization_servers", contains("http://localhost:8080")))
                    .andExpect(jsonPath("$.scopes_supported", contains("diary")));
        }
    }

    @Test
    void theServerDescribesOnlyWhatWorks() throws Exception {
        mvc.perform(get("/.well-known/oauth-authorization-server")).andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("http://localhost:8080"))
                .andExpect(jsonPath("$.authorization_endpoint").value("http://localhost:8080/oauth2/authorize"))
                .andExpect(jsonPath("$.token_endpoint").value("http://localhost:8080/oauth2/token"))
                // Claude needs these two to introduce itself with its web address
                .andExpect(jsonPath("$.client_id_metadata_document_supported").value(true))
                .andExpect(jsonPath("$.token_endpoint_auth_methods_supported", contains("none")))
                .andExpect(jsonPath("$.code_challenge_methods_supported", contains("S256")))
                .andExpect(jsonPath("$.grant_types_supported", contains("authorization_code", "refresh_token")))
                .andExpect(content().string(allOf(not(containsString("introspection")),
                        not(containsString("revocation")), not(containsString("jwks")))));
    }

    // ---------- step 2: the person says yes or no ----------

    @Test
    void thePageSaysWhoAsksAndWhereTheAnswerGoes() throws Exception {
        String state = claude.openSignIn(riya);

        mvc.perform(get("/connect-claude").param("state", state).with(as(riya))).andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("Riya"), containsString("claude.ai</strong>"),
                        not(containsString("program on your computer")))))
                // Chrome also applies form-action to the way back to Claude
                .andExpect(header().string("Content-Security-Policy", not(containsString("form-action"))));
    }

    @Test
    void thePageWarnsWhenAProgramOnTheComputerAsks() throws Exception {
        FakeClaude claudeCode = FakeClaude.code(mvc, "http://localhost:3118/callback");
        String state = claudeCode.openSignIn(riya);

        mvc.perform(get("/connect-claude").param("state", state).with(as(riya)))
                .andExpect(content().string(allOf(containsString("localhost:3118"), containsString("program on your computer"))));
    }

    @Test
    void allowGivesClaudeATokenForExactlyThisPerson() throws Exception {
        assertThat(connections.isConnected(riya)).isFalse();

        Tokens tokens = claude.connect(riya);

        Jwt access = decoder.decode(tokens.access());
        assertThat(access.getSubject()).isEqualTo(String.valueOf(riya));
        assertThat(access.getAudience()).containsExactly("http://localhost:8080/mcp");
        assertThat(Duration.between(access.getIssuedAt(), access.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        assertThat(connections.isConnected(riya)).isTrue();
        assertThat(connections.isConnected(arjun)).isFalse();
    }

    @Test
    void dontAllowGivesNothing() throws Exception {
        String back = claude.press("Don't allow", claude.openSignIn(riya), riya);

        assertThat(FakeClaude.query(back)).containsEntry("error", "access_denied").doesNotContainKey("code");
        assertThat(rows()).isZero();
    }

    @Test
    void everyConnectionNeedsItsOwnClick() throws Exception {
        claude.connect(riya);
        // A second sign-in must show the page again, not run through by itself.
        String next = mvc.perform(claude.signInRequest().with(as(riya))).andReturn().getResponse().getRedirectedUrl();
        assertThat(next).contains("/connect-claude?").doesNotContain("claude.ai/api");
    }

    @Test
    void nobodyCanAnswerForSomeoneElse() throws Exception {
        String riyasState = claude.openSignIn(riya);

        mvc.perform(get("/connect-claude").param("state", riyasState).with(as(arjun))).andExpect(redirectedUrl("/dashboard"));
        assertThat(claude.press("Allow", riyasState, arjun)).isNull();
        assertThat(connections.isConnected(riya)).isFalse();
        assertThat(connections.isConnected(arjun)).isFalse();
    }

    @ParameterizedTest(name = "state [{0}] leads to the dashboard")
    @ValueSource(strings = {"", "made-up"})
    void aPageWithoutASignInLeadsToTheDashboard(String state) throws Exception {
        mvc.perform(get("/connect-claude").param("state", state).with(as(riya))).andExpect(redirectedUrl("/dashboard"));
    }

    // ---------- cheating at step 2 ----------

    @ParameterizedTest(name = "the code is never sent to {0}")
    @ValueSource(strings = {"https://evil.example/callback", "https://claude.ai.evil.example/api/mcp/auth_callback",
            "https://claude.ai/api/mcp/auth_callback?x=1", "http://localhost:3118/callback"})
    void claudeCanOnlyBeSentBackToItsOwnAddress(String address) throws Exception {
        claude.redirectUri = address;
        assertRefusedWithoutRedirect(claude);
    }

    @ParameterizedTest(name = "the code is never sent to {0}")
    @ValueSource(strings = {"http://localhost.evil.example:3118/callback", "http://localhost:3118@evil.example/callback",
            "http://localhost:3118/other", "https://claude.ai/api/mcp/auth_callback", "http://192.168.1.5:3118/callback"})
    void claudeCodeCanOnlyBeSentBackToThisComputer(String address) throws Exception {
        assertRefusedWithoutRedirect(FakeClaude.code(mvc, address));
    }

    @ParameterizedTest(name = "{0} is fine for Claude Code")
    @ValueSource(strings = {"http://localhost:3118/callback", "http://127.0.0.1:54321/callback", "http://localhost/callback"})
    void claudeCodeMayUseAnyPort(String address) throws Exception {
        assertThat(FakeClaude.code(mvc, address).connect(riya).refresh()).isNotBlank();
    }

    @ParameterizedTest(name = "{0} is not Claude")
    @ValueSource(strings = {"https://evil.example/client.json", "https://claude.ai/oauth/other", "claude", "x"})
    void otherAppsAreRefused(String clientId) throws Exception {
        claude.clientId = clientId;
        assertRefusedWithoutRedirect(claude);
    }

    @Test
    void aRequestWithoutScopeOrPkceIsRefused() throws Exception {
        // Spring would skip the Allow page for a request without a scope.
        for (String missing : new String[]{"scope", "code_challenge"}) {
            FakeClaude sloppy = new FakeClaude(mvc);
            sloppy.authorizeParams.remove(missing);
            String back = mvc.perform(sloppy.signInRequest().with(as(riya))).andReturn().getResponse().getRedirectedUrl();
            assertThat(FakeClaude.query(back)).as(missing).containsKey("error").doesNotContainKey("code");
        }
        assertThat(rows()).isZero();
    }

    private void assertRefusedWithoutRedirect(FakeClaude cheat) throws Exception {
        MockHttpServletResponse response = mvc.perform(cheat.signInRequest().with(as(riya))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(rows()).isZero();
    }

    // ---------- step 3: the code becomes tokens ----------

    @Test
    void aStolenCodeIsUselessWithoutTheVerifier() throws Exception {
        String code = FakeClaude.query(claude.press("Allow", claude.openSignIn(riya), riya)).get("code");
        claude.verifier = "the-thief-does-not-know-the-real-one-0123456789abcdef";
        assertThat(claude.swapCode(code).getContentAsString()).contains("invalid_grant");
    }

    @Test
    void aCodeWorksOnlyOnce() throws Exception {
        String code = FakeClaude.query(claude.press("Allow", claude.openSignIn(riya), riya)).get("code");
        assertThat(claude.swapCode(code).getStatus()).isEqualTo(200);
        assertThat(claude.swapCode(code).getContentAsString()).contains("invalid_grant");
    }

    // ---------- step 4: new tokens without asking again ----------

    @Test
    void aRefreshTokenIsReplacedAtEveryUse() throws Exception {
        Tokens first = claude.connect(riya);
        Tokens second = FakeClaude.tokens(claude.refresh(first.refresh()));

        assertThat(second.refresh()).isNotEqualTo(first.refresh());
        assertThat(decoder.decode(second.access()).getSubject()).isEqualTo(String.valueOf(riya));
        assertInvalidGrant(claude.refresh(first.refresh()));                   // the old one is dead
        assertThat(claude.refresh(second.refresh()).getStatus()).isEqualTo(200);
    }

    @Test
    void anExpiredMadeUpOrMisusedRefreshTokenIsRefused() throws Exception {
        assertInvalidGrant(claude.refresh("made-up"));

        Tokens tokens = claude.connect(riya);
        FakeClaude otherApp = FakeClaude.code(mvc, "http://localhost:1/callback");
        assertInvalidGrant(otherApp.refresh(tokens.refresh()));
        otherApp.clientId = "https://evil.example/client.json";
        assertThat(otherApp.refresh(tokens.refresh()).getContentAsString()).contains("invalid_client");

        jdbc.update(MAKE_CONNECTIONS_EXPIRE);
        assertInvalidGrant(claude.refresh(tokens.refresh()));
        assertThat(connections.isConnected(riya)).isFalse();
    }

    /** Claude's docs ask for exactly this answer. Then Claude knows that the person must sign in again. */
    private static void assertInvalidGrant(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"invalid_grant\"");
    }

    // ---------- disconnect ----------

    @Test
    void disconnectCutsOnlyMyClaude() throws Exception {
        Tokens riyas = claude.connect(riya);
        Tokens riyasLaptop = FakeClaude.code(mvc, "http://localhost:3118/callback").connect(riya);
        Tokens arjuns = claude.connect(arjun);
        mvc.perform(get("/dashboard").with(as(riya))).andExpect(content().string(containsString("Your Claude is connected")));

        mvc.perform(post("/dashboard/disconnect").with(as(riya))).andExpect(redirectedUrl("/dashboard"));

        assertInvalidGrant(claude.refresh(riyas.refresh()));
        assertInvalidGrant(FakeClaude.code(mvc, "http://localhost:3118/callback").refresh(riyasLaptop.refresh()));
        assertThat(claude.refresh(arjuns.refresh()).getStatus()).isEqualTo(200);
        mvc.perform(get("/dashboard").with(as(riya))).andExpect(content().string(allOf(
                containsString("not connected"), containsString("http://localhost:8080/mcp"))));
    }

    @Test
    void anotherWebsiteCannotPressDisconnect() throws Exception {
        claude.connect(riya);
        mvc.perform(post("/dashboard/disconnect").with(user(String.valueOf(riya)))).andExpect(status().isForbidden());
        assertThat(connections.isConnected(riya)).isTrue();
    }

    // ---------- what stays in the database ----------

    @Test
    void theNightlyCleanupKeepsOnlyLiveConnections() throws Exception {
        claude.connect(arjun);
        jdbc.update(MAKE_CONNECTIONS_EXPIRE);
        claude.openSignIn(arjun);   // never answered, long ago
        jdbc.update("UPDATE oauth2_authorization SET created_at = now() - INTERVAL '40 days'");
        Tokens live = claude.connect(riya);
        jdbc.update("UPDATE oauth2_authorization SET created_at = now() - INTERVAL '40 days'");
        claude.openSignIn(riya);    // the person is reading the page right now

        connections.deleteOldRows();

        assertThat(rows()).isEqualTo(2);
        assertThat(claude.refresh(live.refresh()).getStatus()).isEqualTo(200);
    }

    private int rows() {
        return jdbc.queryForObject("SELECT count(*) FROM oauth2_authorization", Integer.class);
    }
}
