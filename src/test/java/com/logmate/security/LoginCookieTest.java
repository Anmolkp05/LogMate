package com.logmate.security;

import com.logmate.support.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** The cookie as a real browser gets it. Needs the real Tomcat, because MockMvc ignores the cookie settings. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LoginCookieTest {

    @LocalServerPort
    int port;

    @Test
    void theLoginCookieIsHiddenFromScriptsAndLastsSevenDays() throws Exception {
        // The Java client doesn't follow redirects by default, so this never reaches Google.
        try (HttpClient client = HttpClient.newHttpClient()) {
            var pressLogin = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/oauth2/authorization/google")).build();
            var cookies = client.send(pressLogin, HttpResponse.BodyHandlers.discarding()).headers().allValues("Set-Cookie");

            assertThat(cookies).filteredOn(cookie -> cookie.startsWith("SESSION=")).singleElement().asString()
                    .contains("; HttpOnly")          // a script on the page can't read it
                    .contains("; SameSite=Lax")      // other sites can't send it along with their forms
                    .contains("; Max-Age=604800");   // 7 days in seconds
        }
    }
}
