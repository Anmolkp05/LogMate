package com.logmate.support;

import com.jayway.jsonpath.JsonPath;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Connects to LogMate step by step, like the real Claude and the person's browser do together.
 * The fields hold what it sends, so a test can change one thing and see that it is refused.
 */
public class FakeClaude {

    public static final String WEB = "https://claude.ai/oauth/mcp-oauth-client-metadata";
    public static final String CODE = "https://claude.ai/oauth/claude-code-client-metadata";

    public record Tokens(String access, String refresh) {
    }

    // PKCE: Claude keeps the verifier and first sends only its hash. Later it shows the verifier.
    public String verifier = "a-long-random-text-that-only-this-claude-knows-0123456789";
    public String clientId = WEB;
    public String redirectUri = "https://claude.ai/api/mcp/auth_callback";
    public final Map<String, String> authorizeParams = new HashMap<>();

    private final MockMvc mvc;

    public FakeClaude(MockMvc mvc) {
        this.mvc = mvc;
        authorizeParams.put("response_type", "code");
        authorizeParams.put("scope", "diary");
        authorizeParams.put("state", "claudes-state");
        authorizeParams.put("code_challenge", sha256(verifier));
        authorizeParams.put("code_challenge_method", "S256");
        authorizeParams.put("resource", "http://localhost:8080/mcp");
    }

    public static FakeClaude code(MockMvc mvc, String redirectUri) {
        FakeClaude claude = new FakeClaude(mvc);
        claude.clientId = CODE;
        claude.redirectUri = redirectUri;
        return claude;
    }

    /** All steps at once: the person is logged in and presses Allow. */
    public Tokens connect(long userId) throws Exception {
        return tokens(swapCode(query(press("Allow", openSignIn(userId), userId)).get("code")));
    }

    /** The address that Claude opens in the browser. */
    public MockHttpServletRequestBuilder signInRequest() {
        MockHttpServletRequestBuilder request = get("/oauth2/authorize")
                .queryParam("client_id", clientId).queryParam("redirect_uri", redirectUri);
        authorizeParams.forEach(request::queryParam);
        return request;
    }

    /** Returns the "state" of the Allow page that the browser is sent to. */
    public String openSignIn(long userId) throws Exception {
        String page = send(signInRequest().with(IntegrationTest.as(userId))).getRedirectedUrl();
        return query(page).get("state");
    }

    /** Presses a button on the Allow page. Returns where the browser goes next. */
    public String press(String button, String state, long userId) throws Exception {
        MockHttpServletRequestBuilder form = post("/oauth2/authorize").with(IntegrationTest.as(userId))
                .param("client_id", clientId).param("state", state);
        return send(button.equals("Allow") ? form.param("scope", "diary") : form).getRedirectedUrl();
    }

    public MockHttpServletResponse swapCode(String code) throws Exception {
        return send(post("/oauth2/token").param("grant_type", "authorization_code").param("code", code)
                .param("redirect_uri", redirectUri).param("client_id", clientId).param("code_verifier", verifier));
    }

    public MockHttpServletResponse refresh(String refreshToken) throws Exception {
        return send(post("/oauth2/token").param("grant_type", "refresh_token")
                .param("refresh_token", refreshToken).param("client_id", clientId));
    }

    public static Tokens tokens(MockHttpServletResponse response) throws Exception {
        String json = response.getContentAsString();
        if (response.getStatus() != 200) {
            throw new AssertionError("No tokens: " + response.getStatus() + " " + json);
        }
        return new Tokens(JsonPath.read(json, "$.access_token"), JsonPath.read(json, "$.refresh_token"));
    }

    public static Map<String, String> query(String url) {
        Map<String, String> values = new HashMap<>();
        UriComponentsBuilder.fromUriString(url).build().getQueryParams().toSingleValueMap().forEach((key, value) ->
                values.put(key, value == null ? null : URLDecoder.decode(value, StandardCharsets.UTF_8)));
        return values;
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
