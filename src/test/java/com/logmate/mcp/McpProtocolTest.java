package com.logmate.mcp;

import com.logmate.entry.EntryType;
import com.logmate.support.FakeClaude;
import com.logmate.support.TestcontainersConfiguration;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The closest thing to "Claude talking to LogMate": a real MCP client (the official
 * MCP Java SDK) connects over HTTP to the real server, like claude.ai will.
 */
@AutoConfigureMockMvc
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class McpProtocolTest {

    private long riya;

    @LocalServerPort
    int port;

    /** Only for the sign-in, which needs a logged-in browser. The MCP calls go over real HTTP. */
    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE entries, users, oauth2_authorization RESTART IDENTITY CASCADE");
        riya = jdbc.queryForObject("INSERT INTO users (name) VALUES ('Riya') RETURNING id", Long.class);
    }

    private McpSyncClient clientOf(long userId) throws Exception {
        return client(new FakeClaude(mvc).connect(userId).access());
    }

    private McpSyncClient client(String accessToken) {
        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                .endpoint("/mcp")
                .httpRequestCustomizer((request, method, uri, body, context) -> {
                    if (accessToken != null) {
                        request.header("Authorization", "Bearer " + accessToken);
                    }
                })
                .build();
        return McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build();
    }

    @Test
    void claudeStyleConnectionListsAllEightTools() throws Exception {
        try (McpSyncClient mcp = clientOf(riya)) {
            McpSchema.InitializeResult init = mcp.initialize();
            assertThat(init.serverInfo().name()).isEqualTo("logmate");

            assertThat(mcp.listTools().tools())
                    .extracting(McpSchema.Tool::name)
                    .containsExactlyInAnyOrder("add_entry", "list_entries", "get_entry",
                            "update_entry", "complete_task", "delete_entry", "get_profile", "update_profile");
        }
    }

    @Test
    void deleteToolIsMarkedDestructiveSoClaudeAsksFirst() throws Exception {
        try (McpSyncClient mcp = clientOf(riya)) {
            mcp.initialize();
            McpSchema.Tool delete = mcp.listTools().tools().stream()
                    .filter(t -> t.name().equals("delete_entry")).findFirst().orElseThrow();
            assertThat(delete.annotations().destructiveHint()).isTrue();
        }
    }

    @Test
    void addEntryOverMcpIsSaved() throws Exception {
        try (McpSyncClient mcp = clientOf(riya)) {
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
    void claudeIsToldAboutEveryEntryType() throws Exception {
        try (McpSyncClient mcp = clientOf(riya)) {
            mcp.initialize();
            McpSchema.Tool add = mcp.listTools().tools().stream()
                    .filter(t -> t.name().equals("add_entry")).findFirst().orElseThrow();

            // Claude only knows what is written here. A new type that is missing would never be used.
            assertThat(Arrays.stream(EntryType.values()).map(Enum::name))
                    .allSatisfy(type -> assertThat(add.description()).contains(type));

            assertThat(mcp.callTool(new McpSchema.CallToolRequest("add_entry", Map.of(
                    "type", "DIARY", "title", "A good day"))).isError()).isNotEqualTo(Boolean.TRUE);
        }
        assertThat(jdbc.queryForObject("SELECT type FROM entries", String.class)).isEqualTo("DIARY");
    }

    @Test
    void badToolInputComesBackAsAToolErrorNotACrash() throws Exception {
        try (McpSyncClient mcp = clientOf(riya)) {
            mcp.initialize();
            McpSchema.CallToolResult result = mcp.callTool(new McpSchema.CallToolRequest("add_entry", Map.of(
                    "type", "PROJECT", "title", "x", "entryDate", "tomorrow")));

            assertThat(result.isError()).isTrue();
            assertThat(result.content().toString()).contains("entryDate");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM entries", Integer.class)).isZero();
    }

    @Test
    void updateProfileOverMcpAcceptsNestedLists() throws Exception {
        try (McpSyncClient mcp = clientOf(riya)) {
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
    void twoPeopleConnectedAtTheSameTimeEachSeeOnlyTheirOwnDiary() throws Exception {
        long arjun = jdbc.queryForObject("INSERT INTO users (name) VALUES ('Arjun') RETURNING id", Long.class);
        try (McpSyncClient riyasClaude = clientOf(riya); McpSyncClient arjunsClaude = clientOf(arjun)) {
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
    void connectionWithoutATokenIsRefused() {
        try (McpSyncClient mcp = client(null)) {
            assertThatThrownBy(mcp::initialize).isInstanceOf(RuntimeException.class);
        }
    }
}
