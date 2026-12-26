package com.logmate.mcp;

import com.logmate.support.TestcontainersConfiguration;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The closest thing to "Claude talking to LogMate": a real MCP client (the official
 * MCP Java SDK) connects over HTTP to the real server, like claude.ai will.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class McpProtocolTest {

    /**
     * The real /mcp door stays closed until Claude can sign in with OAuth (see SecurityConfig).
     * These tests need a way in, so they put their own door in front: a header names the user.
     */
    @TestConfiguration
    static class TestDoor {
        @Bean
        @Order(0)
        SecurityFilterChain testDoor(HttpSecurity http) throws Exception {
            Filter logInFromHeader = (request, response, chain) -> {
                String userId = ((HttpServletRequest) request).getHeader(USER_HEADER);
                if (userId != null) {
                    SecurityContextHolder.getContext().setAuthentication(
                            UsernamePasswordAuthenticationToken.authenticated(userId, null, List.of()));
                }
                chain.doFilter(request, response);
            };
            return http.securityMatcher("/mcp")
                    .csrf(AbstractHttpConfigurer::disable)
                    .addFilterBefore(logInFromHeader, AnonymousAuthenticationFilter.class)
                    .authorizeHttpRequests(paths -> paths.anyRequest().authenticated())
                    .build();
        }
    }

    private static final String USER_HEADER = "X-Test-User";

    private long riya;

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE entries, users RESTART IDENTITY CASCADE");
        riya = jdbc.queryForObject("INSERT INTO users (name) VALUES ('Riya') RETURNING id", Long.class);
    }

    private McpSyncClient client(Long userId) {
        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                .endpoint("/mcp")
                .httpRequestCustomizer((request, method, uri, body, context) -> {
                    if (userId != null) {
                        request.header(USER_HEADER, String.valueOf(userId));
                    }
                })
                .build();
        return McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build();
    }

    @Test
    void claudeStyleConnectionListsAllEightTools() {
        try (McpSyncClient mcp = client(riya)) {
            McpSchema.InitializeResult init = mcp.initialize();
            assertThat(init.serverInfo().name()).isEqualTo("logmate");

            assertThat(mcp.listTools().tools())
                    .extracting(McpSchema.Tool::name)
                    .containsExactlyInAnyOrder("add_entry", "list_entries", "get_entry",
                            "update_entry", "complete_task", "delete_entry", "get_profile", "update_profile");
        }
    }

    @Test
    void deleteToolIsMarkedDestructiveSoClaudeAsksFirst() {
        try (McpSyncClient mcp = client(riya)) {
            mcp.initialize();
            McpSchema.Tool delete = mcp.listTools().tools().stream()
                    .filter(t -> t.name().equals("delete_entry")).findFirst().orElseThrow();
            assertThat(delete.annotations().destructiveHint()).isTrue();
        }
    }

    @Test
    void addEntryOverMcpIsSaved() {
        try (McpSyncClient mcp = client(riya)) {
            mcp.initialize();
            McpSchema.CallToolResult result = mcp.callTool(new McpSchema.CallToolRequest("add_entry", Map.of(
                    "type", "PROJECT", "title", "Added by Claude", "tags", java.util.List.of("MCP"))));

            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
        }
        assertThat(jdbc.queryForObject(
                "SELECT title FROM entries WHERE 'mcp' = ANY(tags)", String.class))
                .isEqualTo("Added by Claude");
    }

    @Test
    void badToolInputComesBackAsAToolErrorNotACrash() {
        try (McpSyncClient mcp = client(riya)) {
            mcp.initialize();
            McpSchema.CallToolResult result = mcp.callTool(new McpSchema.CallToolRequest("add_entry", Map.of(
                    "type", "PROJECT", "title", "x", "entryDate", "tomorrow")));

            assertThat(result.isError()).isTrue();
            assertThat(result.content().toString()).contains("entryDate");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM entries", Integer.class)).isZero();
    }

    @Test
    void updateProfileOverMcpAcceptsNestedLists() {
        try (McpSyncClient mcp = client(riya)) {
            mcp.initialize();
            McpSchema.CallToolResult result = mcp.callTool(new McpSchema.CallToolRequest("update_profile", Map.of(
                    "headline", "Java backend developer",
                    "skills", java.util.List.of(Map.of("category", "Backend", "items", java.util.List.of("Spring Boot"))),
                    "education", java.util.List.of(Map.of("institution", "Uni", "score", "7.99/10")))));
            assertThat(result.isError()).as(result.content().toString()).isNotEqualTo(Boolean.TRUE);
        }
        assertThat(jdbc.queryForObject("SELECT profile->'skills'->0->>'category' FROM users", String.class))
                .isEqualTo("Backend");
    }

    @Test
    void twoPeopleConnectedAtTheSameTimeEachSeeOnlyTheirOwnDiary() {
        long arjun = jdbc.queryForObject("INSERT INTO users (name) VALUES ('Arjun') RETURNING id", Long.class);
        try (McpSyncClient riyasClaude = client(riya); McpSyncClient arjunsClaude = client(arjun)) {
            riyasClaude.initialize();
            arjunsClaude.initialize();
            riyasClaude.callTool(new McpSchema.CallToolRequest("add_entry", Map.of("type", "TASK", "title", "from Riya")));
            arjunsClaude.callTool(new McpSchema.CallToolRequest("add_entry", Map.of("type", "TASK", "title", "from Arjun")));

            var list = new McpSchema.CallToolRequest("list_entries", Map.of());
            assertThat(riyasClaude.callTool(list).content().toString()).contains("from Riya").doesNotContain("from Arjun");
            assertThat(arjunsClaude.callTool(list).content().toString()).contains("from Arjun").doesNotContain("from Riya");
        }
    }

    @Test
    void connectionWithoutALoginIsRefused() {
        try (McpSyncClient mcp = client(null)) {
            assertThatThrownBy(mcp::initialize).isInstanceOf(RuntimeException.class);
        }
    }
}
