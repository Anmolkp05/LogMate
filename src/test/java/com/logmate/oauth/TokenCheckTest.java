package com.logmate.oauth;

import com.logmate.support.FakeClaude;
import com.logmate.support.IntegrationTest;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContext;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.DefaultOAuth2TokenContext;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What /mcp accepts as proof. Each forged token has exactly one thing wrong with it. */
class TokenCheckTest extends IntegrationTest {

    private static final String REAL_KEY = "test-signing-key-0123456789abcdef";   // application-test.properties
    private static final String OUR_MCP = "http://localhost:8080/mcp";

    @Autowired
    RegisteredClientRepository clients;

    @BeforeEach
    void setUp() {
        createOwner();
    }

    @Test
    void aGoodTokenOpensTheDoor() throws Exception {
        // Also proves that the forged tokens below fail for their one mistake, not for another reason.
        listEntriesWith(forge(REAL_KEY, "http://localhost:8080", OUR_MCP, "diary", 900)).andExpect(status().isOk());
        listEntriesWith(new FakeClaude(mvc).connect(ownerId).access()).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "a token with {0} is refused")
    @ValueSource(strings = {"another key", "another issuer", "another audience", "no audience", "an old date", "no signature", "a changed user"})
    void aForgedTokenIsRefused(String problem) throws Exception {
        String us = "http://localhost:8080";
        String token = switch (problem) {
            case "another key" -> forge("another-signing-key-0123456789abc", us, OUR_MCP, "diary", 900);
            case "another issuer" -> forge(REAL_KEY, "https://evil.example", OUR_MCP, "diary", 900);
            case "another audience" -> forge(REAL_KEY, us, "https://other-app.example/mcp", "diary", 900);
            case "no audience" -> forge(REAL_KEY, us, null, "diary", 900);
            case "an old date" -> forge(REAL_KEY, us, OUR_MCP, "diary", -120);
            case "no signature" -> new PlainJWT(claims(us, OUR_MCP, "diary", 900)).serialize();
            case "a changed user" -> {
                String[] good = forge(REAL_KEY, us, OUR_MCP, "diary", 900).split("\\.");
                String otherUser = new PlainJWT(new JWTClaimsSet.Builder(claims(us, OUR_MCP, "diary", 900))
                        .subject("999").build()).serialize().split("\\.")[1];
                yield good[0] + "." + otherUser + "." + good[2];
            }
            default -> throw new IllegalArgumentException(problem);
        };
        listEntriesWith(token).andExpect(status().isUnauthorized()).andExpect(content().string(""));
    }

    @Test
    void aTokenWithoutTheDiaryPermissionIsRefused() throws Exception {
        listEntriesWith(forge(REAL_KEY, "http://localhost:8080", OUR_MCP, "other", 900)).andExpect(status().isForbidden());
    }

    @Test
    void aTokenInTheAddressIsIgnored() throws Exception {
        // Addresses end up in logs and in the browser history, so a token there must never work.
        String token = new FakeClaude(mvc).connect(ownerId).access();
        mvc.perform(listEntries().queryParam("access_token", token)).andExpect(status().isUnauthorized());
    }

    @Test
    void claudesTokenDoesNotOpenTheWebsite() throws Exception {
        String token = new FakeClaude(mvc).connect(ownerId).access();
        mvc.perform(get("/api/me/entries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isUnauthorized());
    }

    @Test
    void aShortSigningKeyStopsTheApp() {
        assertThatThrownBy(() -> new ClaudeTokens("too-short", "http://localhost:8080"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("OAUTH_SIGNING_KEY");
    }

    @Test
    void withoutAKeyEveryStartMakesItsOwn() {
        // A token from before the restart stops working. Claude then uses its refresh token.
        String before = tokenFrom(new ClaudeTokens("", "http://localhost:8080"));
        ClaudeTokens afterRestart = new ClaudeTokens("", "http://localhost:8080");

        assertThat(afterRestart.claudeTokenDecoder().decode(tokenFrom(afterRestart)).getSubject()).isEqualTo("7");
        assertThatThrownBy(() -> afterRestart.claudeTokenDecoder().decode(before)).isInstanceOf(BadJwtException.class);
    }

    private String tokenFrom(ClaudeTokens start) {
        return start.claudeTokenGenerator().generate(DefaultOAuth2TokenContext.builder()
                .registeredClient(clients.findByClientId(FakeClaude.WEB))
                .principal(UsernamePasswordAuthenticationToken.authenticated("7", null, List.of()))
                .authorizationServerContext(new AuthorizationServerContext() {
                    @Override
                    public String getIssuer() {
                        return "http://localhost:8080";
                    }

                    @Override
                    public AuthorizationServerSettings getAuthorizationServerSettings() {
                        return AuthorizationServerSettings.builder().build();
                    }
                })
                .tokenType(OAuth2TokenType.ACCESS_TOKEN)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .build()).getTokenValue();
    }

    // ---------- helpers ----------

    private ResultActions listEntriesWith(String token) throws Exception {
        return mvc.perform(listEntries().header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder listEntries() {
        return post("/mcp").contentType("application/json").accept("application/json", "text/event-stream").content("""
                {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"list_entries","arguments":{}}}""");
    }

    private JWTClaimsSet claims(String issuer, String audience, String scope, int secondsLeft) {
        Instant expires = Instant.now().plusSeconds(secondsLeft);
        return new JWTClaimsSet.Builder().subject(String.valueOf(ownerId)).issuer(issuer).audience(audience)
                .claim("scope", scope).issueTime(Date.from(expires.minusSeconds(900))).expirationTime(Date.from(expires)).build();
    }

    private String forge(String key, String issuer, String audience, String scope, int secondsLeft) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims(issuer, audience, scope, secondsLeft));
        jwt.sign(new MACSigner(key));
        return jwt.serialize();
    }
}
