package com.logmate.security;

import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.session.autoconfigure.SessionTimeout;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Which requests cost a session row. GoogleLoginTest checks that a login creates one and logout removes it. */
class SessionStoreTest extends IntegrationTest {

    @Autowired
    SessionTimeout timeout;

    @ParameterizedTest(name = "a visitor on {0} gets no session")
    @ValueSource(strings = {"/", "/?error", "/dashboard", "/api/me/entries", "/wp-admin", "/css/app.css", "/actuator/health/liveness",
            "/oauth2/authorize", "/oauth2/authorize?response_type=code&client_id=bot", "/oauth2/token", "/connect-claude",
            "/.well-known/oauth-authorization-server", "/.well-known/oauth-protected-resource/mcp", "/mcp"})
    void visitorsAndBotsNeverFillTheDatabase(String path) throws Exception {
        var response = mvc.perform(get(path)).andReturn().getResponse();
        assertThat(response.getCookie("SESSION")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session", Integer.class)).isZero();
    }

    @Test
    void aLoginLastsSevenDays() {
        assertThat(timeout.getTimeout()).isEqualTo(Duration.ofDays(7));
    }
}
