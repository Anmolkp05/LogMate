package com.logmate.security;

import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Who may open what, checked through the full app. GoogleLoginTest covers the login itself. */
class SecurityIntegrationTest extends IntegrationTest {

    private static final String ENTRY = "{\"type\":\"PROJECT\",\"title\":\"sneaky\"}";

    @Autowired
    CurrentUser currentUser;

    @BeforeEach
    void setUp() {
        createOwner();
    }

    @ParameterizedTest(name = "{0} is open to everyone")
    @ValueSource(strings = {"/", "/css/app.css", "/images/favicon.svg", "/fonts/dm-sans-var.woff2", "/actuator/health/liveness"})
    void openPages(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test
    void theApiAnswers401WithoutALogin() throws Exception {
        mvc.perform(get("/api/me/entries")).andExpect(status().isUnauthorized()).andExpect(content().string(""));
        mvc.perform(get("/api/me/profile")).andExpect(status().isUnauthorized()).andExpect(content().string(""));
    }

    @ParameterizedTest(name = "{0} sends a visitor to the login page")
    @ValueSource(strings = {"/dashboard", "/admin", "/cssx", "/errors", "/actuator/env"})
    void otherPagesSendVisitorsToTheLogin(String path) throws Exception {
        // Deny by default: without a login you can't even learn whether a page exists.
        mvc.perform(get(path)).andExpect(redirectedUrl("/")).andExpect(content().string(""));
    }

    @ParameterizedTest(name = "{0} is gone")
    @ValueSource(strings = {"/api/public/anmol/entries", "/api/public/anmol/profile", "/api/users/anmol"})
    void theOldPublicAddressesAreGone(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(owner())).andExpect(status().isNotFound());
    }

    @Test
    void aWriteNeedsALoginAndACsrfToken() throws Exception {
        var write = post("/api/me/entries").contentType("application/json").content(ENTRY);
        mvc.perform(write).andExpect(status().isForbidden());                             // neither
        mvc.perform(post("/api/me/entries").contentType("application/json").content(ENTRY)
                .with(csrf())).andExpect(status().isUnauthorized());                      // only the token
        mvc.perform(post("/api/me/entries").contentType("application/json").content(ENTRY)
                .with(user(String.valueOf(ownerId)))).andExpect(status().isForbidden());  // only the login
        assertThat(jdbc.queryForObject("SELECT count(*) FROM entries", Integer.class)).isZero();

        mvc.perform(post("/api/me/entries").contentType("application/json").content(ENTRY)
                .with(owner())).andExpect(status().isCreated());                          // both
    }

    @Test
    void claudesDoorIsClosedEvenForALoggedInPerson() throws Exception {
        mvc.perform(post("/mcp").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/mcp").contentType("application/json").content("{}").with(owner()))
                .andExpect(status().is4xxClientError());
        // The key that opened everybody's data in earlier versions
        mvc.perform(post("/mcp?api_key=test-key-0123456789abcdef").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void askingForTheCurrentUserWithoutALoginFailsInsteadOfGuessing() {
        SecurityContextHolder.clearContext();
        assertThatThrownBy(() -> currentUser.id()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void securityHeadersAreSentOnce() throws Exception {
        var response = mvc.perform(get("/")).andReturn().getResponse();
        for (String header : new String[]{"Content-Security-Policy", "X-Content-Type-Options", "X-Frame-Options", "Referrer-Policy"}) {
            assertThat(response.getHeaders(header)).as(header).hasSize(1);
        }
    }
}
