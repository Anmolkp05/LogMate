package com.logmate.security;

import com.logmate.support.TestcontainersConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression test for a real bug found in the Step 2 filter.
 *
 * The old filter compared the RAW url text with "/mcp". Attackers can write the same
 * path in disguise ("/mcp;x=1", "/%6Dcp") and the old filter let them in WITHOUT a key.
 *
 * This test starts the real Tomcat server on a random port and sends hand-written
 * HTTP requests over a socket (normal HTTP clients would "clean up" the URL for us,
 * hiding the bug). Every disguised path must be rejected (401) or not found (404),
 * never succeed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PathBypassTest {

    private static final String MCP_INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
            "capabilities":{},"clientInfo":{"name":"attacker","version":"1"}}}""";

    @LocalServerPort
    int port;

    @ParameterizedTest(name = "POST {0} without a login is blocked")
    @ValueSource(strings = {"/mcp", "/mcp;x=1", "/mcp;jsessionid=abc", "/%6Dcp", "/%6dcp",
            "/mcp/", "/./mcp", "/css/../mcp", "/css/%2E%2E/mcp", "//mcp", "/MCP"})
    void disguisedMcpPathsAreBlocked(String path) throws Exception {
        assertThat(rawStatus("POST", path, MCP_INITIALIZE)).isIn(400, 401, 403, 404);
    }

    @ParameterizedTest(name = "GET {0} without a login is blocked")
    @ValueSource(strings = {"/api/me/entries", "/api;x/me/entries", "/api/me/entries;x=1", "/api/%6De/entries",
            "/css/../api/me/entries", "/css/%2E%2E/api/me/entries", "//api/me/entries", "/api/./me/entries",
            "/API/me/entries", "/error/../api/me/entries", "/css/..;/api/me/entries"})
    void disguisedApiPathsAreBlocked(String path) throws Exception {
        assertThat(rawStatus("GET", path, "")).isIn(302, 400, 401, 404);
    }

    /** Sends a hand-written HTTP/1.1 request and returns the status code. */
    private int rawStatus(String method, String path, String body) throws Exception {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String head = method + " " + path + " HTTP/1.1\r\n"
                + "Host: localhost\r\n"
                + "Connection: close\r\n"
                + "Content-Type: application/json\r\n"
                + "Accept: application/json, text/event-stream\r\n"
                + "Content-Length: " + bodyBytes.length + "\r\n\r\n";
        try (Socket socket = new Socket("localhost", port)) {
            OutputStream out = socket.getOutputStream();
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(bodyBytes);
            out.flush();
            String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            // First line looks like: "HTTP/1.1 401 "
            return Integer.parseInt(response.split(" ")[1]);
        }
    }
}
