package com.logmate.security;

import com.logmate.support.FakeClaude;
import com.logmate.support.FakeGoogle;
import com.logmate.support.IntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The whole login, from the button to the dashboard. Only Google itself is fake. */
class GoogleLoginTest extends IntegrationTest {

    private static final FakeGoogle google = new FakeGoogle();

    @DynamicPropertySource
    static void useTheFakeGoogle(DynamicPropertyRegistry registry) {
        String provider = "spring.security.oauth2.client.provider.google.";
        registry.add(provider + "token-uri", () -> google.url("/token"));
        registry.add(provider + "jwk-set-uri", () -> google.url("/certs"));
        registry.add(provider + "user-info-uri", () -> google.url("/userinfo"));
    }

    @BeforeEach
    void normalLogin() {
        google.reset();
    }

    // ---------- the normal way in ----------

    @Test
    void theButtonLeadsToGoogleAndAsksOnlyForTheName() throws Exception {
        Browser browser = new Browser();
        String url = browser.pressLogin();

        assertThat(url).startsWith("https://accounts.google.com/");
        assertThat(query(url))
                .containsEntry("client_id", "test-client-id")
                .containsEntry("scope", "openid profile")
                .containsEntry("redirect_uri", "http://localhost/login/oauth2/code/google")
                .containsKeys("state", "nonce");
    }

    @Test
    void firstLoginCreatesAnAccountAndOpensTheDashboard() throws Exception {
        Browser browser = new Browser();
        browser.login().andExpectDashboard();

        browser.open("/dashboard", ", Riya Sharma</span>");
        assertThat(count("users")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT provider || ':' || subject FROM user_identities", String.class))
                .isEqualTo("google:google-1");
    }

    @Test
    void laterLoginsFindTheSameAccountAndKeepAChangedName() throws Exception {
        new Browser().login().andExpectDashboard();
        jdbc.update("UPDATE users SET name = 'Riya (edited)'");

        Browser secondDay = new Browser();
        secondDay.login().andExpectDashboard();

        secondDay.open("/dashboard", ", Riya (edited)</span>");
        assertThat(count("users")).isEqualTo(1);
    }

    @Test
    void twoGoogleAccountsAreTwoUsersEvenWithTheSameName() throws Exception {
        Browser riya = new Browser();
        riya.login().andExpectDashboard();
        google.subject = "google-2";
        Browser otherRiya = new Browser();
        otherRiya.login().andExpectDashboard();
        jdbc.update("""
                INSERT INTO entries (user_id, type, title)
                SELECT user_id, 'LEARNING', 'secret of ' || subject FROM user_identities""");

        // The entry goes to whoever holds the session cookie, all the way from the real login.
        riya.open("/api/me/entries", "secret of google-1");
        otherRiya.open("/api/me/entries", "secret of google-2");
        mvc.perform(riya.use(get("/api/me/entries"))).andExpect(content().string(not(containsString("google-2"))));
        assertThat(count("users")).isEqualTo(2);
    }

    @Test
    void aMissingNameDoesNotBlockTheLogin() throws Exception {
        google.name = null;
        Browser browser = new Browser();
        browser.login().andExpectDashboard();
        browser.open("/dashboard", ", New user</span>");
    }

    @Test
    void aNameWithHtmlIsShownAsText() throws Exception {
        google.name = "<script>alert(1)</script>";
        Browser browser = new Browser();
        browser.login().andExpectDashboard();
        browser.open("/dashboard", "&lt;script&gt;");
    }

    @Test
    void connectingClaudeContinuesAfterTheLogin() throws Exception {
        // Claude opens the sign-in page in a browser where nobody is logged in yet.
        Browser browser = new Browser();
        assertThat(browser.send(new FakeClaude(mvc).signInRequest()).getRedirectedUrl()).isEqualTo("/");
        browser.login();
        assertThat(browser.lastRedirect).startsWith("http://localhost/oauth2/authorize?").contains("claude.ai");

        String page = browser.send(get(URI.create(browser.lastRedirect))).getRedirectedUrl();
        assertThat(page).contains("/connect-claude?");
        browser.open(URI.create(page).getRawPath() + "?state=" + query(page).get("state"), "Allow Claude to use your diary?");

        // Google's token for this person must not end up next to the connection.
        assertThat(jdbc.queryForObject("SELECT attributes FROM oauth2_authorization", String.class))
                .doesNotContain("google").doesNotContain("Riya");

        // The page is used once: the next login ends on the dashboard again.
        browser.login().andExpectDashboard();
    }

    @Test
    void aLoggedInPersonSkipsTheLoginPage() throws Exception {
        Browser browser = new Browser();
        browser.login();
        mvc.perform(browser.use(get("/"))).andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    void logoutEndsTheLogin() throws Exception {
        Browser browser = new Browser();
        browser.login().andExpectDashboard();

        mvc.perform(browser.use(post("/logout")).with(csrfToken())).andExpect(redirectedUrl("/"));

        assertThat(count("spring_session")).isZero();
        mvc.perform(browser.use(get("/dashboard"))).andExpect(redirectedUrl("/"));
        mvc.perform(browser.use(get("/api/me/entries"))).andExpect(status().isUnauthorized());
    }

    @Test
    void theLoginIsKeptInTheDatabaseUnderTheUsersId() throws Exception {
        // Every request reads the login back from PostgreSQL, so an app restart logs nobody out.
        new Browser().login().andExpectDashboard();
        assertThat(jdbc.queryForObject("SELECT principal_name FROM spring_session", String.class))
                .isEqualTo(jdbc.queryForObject("SELECT id::text FROM users", String.class));
    }

    @Test
    void theCookieIsReplacedAtLogin() throws Exception {
        // Session fixation: whoever knew the cookie from before the login must not be logged in too.
        Browser browser = new Browser();
        String url = browser.pressLogin();
        Cookie before = browser.session;
        google.nonce = query(url).get("nonce");
        browser.comeBackFromGoogle(query(url).get("state"));

        assertThat(browser.session.getValue()).isNotEqualTo(before.getValue());
        mvc.perform(get("/api/me/entries").cookie(before)).andExpect(status().isUnauthorized());
    }

    // ---------- forged or broken logins ----------

    @ParameterizedTest(name = "a token with {0} is refused")
    @ValueSource(strings = {"wrong signature", "wrong issuer", "wrong audience", "expired", "wrong nonce"})
    void aBadTokenFromGoogleIsRefused(String problem) throws Exception {
        Browser browser = new Browser();
        String url = browser.pressLogin();
        google.nonce = query(url).get("nonce");
        switch (problem) {
            case "wrong signature" -> google.signingKey = FakeGoogle.newKey();
            case "wrong issuer" -> google.issuer = "https://evil.example";
            case "wrong audience" -> google.audience = "some-other-app";
            case "expired" -> google.expiresAt = Instant.now().minusSeconds(600);
            case "wrong nonce" -> google.nonce = "from-another-login";
        }

        assertRefused(browser, query(url).get("state"));
    }

    @Test
    void anAnswerThatDoesNotBelongToThisBrowserIsRefused() throws Exception {
        // An attacker could send a victim a finished login link, to log them in to the ATTACKER'S account.
        // "state" stops that: it must match the login that this browser started.
        Browser attacker = new Browser();
        String attackersState = query(attacker.pressLogin()).get("state");

        Browser victim = new Browser();
        victim.pressLogin();
        assertRefused(victim, attackersState);
    }

    @Test
    void sayingNoAtGoogleShowsTheLoginPageAgain() throws Exception {
        Browser browser = new Browser();
        String state = query(browser.pressLogin()).get("state");
        mvc.perform(browser.use(get("/login/oauth2/code/google").param("error", "access_denied").param("state", state)))
                .andExpect(redirectedUrl("/?error"));
        mvc.perform(get("/").param("error", "")).andExpect(status().isOk())
                .andExpect(content().string(containsString("The login did not work")));
    }

    private void assertRefused(Browser browser, String state) throws Exception {
        browser.comeBackFromGoogle(state);
        assertThat(browser.lastRedirect).isEqualTo("/?error");
        mvc.perform(browser.use(get("/api/me/entries"))).andExpect(status().isUnauthorized());
        assertThat(count("users")).isZero();
    }

    // ---------- helpers ----------

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private static Map<String, String> query(String url) {
        Map<String, String> values = new java.util.HashMap<>();
        UriComponentsBuilder.fromUriString(url).build().getQueryParams().toSingleValueMap()
                .forEach((key, value) -> values.put(key, URLDecoder.decode(value, StandardCharsets.UTF_8)));
        return values;
    }

    /** Remembers its session between requests, like one browser window. */
    private class Browser {

        private Cookie session;
        private String lastRedirect;

        MockHttpServletRequestBuilder use(MockHttpServletRequestBuilder request) {
            return session == null ? request : request.cookie(session);
        }

        /** Sends a request and keeps the cookie, if the answer sets a new one. */
        MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
            MockHttpServletResponse response = mvc.perform(use(request)).andReturn().getResponse();
            if (response.getCookie("SESSION") != null) {
                session = response.getCookie("SESSION");
            }
            return response;
        }

        /** Returns the Google address that the button leads to. */
        String pressLogin() throws Exception {
            return send(get("/oauth2/authorization/google")).getRedirectedUrl();
        }

        void comeBackFromGoogle(String state) throws Exception {
            lastRedirect = send(get("/login/oauth2/code/google")
                    .param("code", "one-time-code").param("state", state)).getRedirectedUrl();
        }

        Browser login() throws Exception {
            Map<String, String> sent = query(pressLogin());
            google.nonce = sent.get("nonce");
            comeBackFromGoogle(sent.get("state"));
            return this;
        }

        void andExpectDashboard() {
            assertThat(lastRedirect).isEqualTo("/dashboard");
        }

        void open(String path, String expectedText) throws Exception {
            mvc.perform(use(get(path))).andExpect(status().isOk())
                    .andExpect(content().string(containsString(expectedText)));
        }
    }
}
