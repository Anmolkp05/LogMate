package com.logmate.security;

import com.logmate.common.NotFoundException;
import com.logmate.entry.EntryDtos.EntryResponse;
import com.logmate.entry.EntryType;
import com.logmate.mcp.DiaryTools;
import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.ClassUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The most important promise of LogMate: no user can see or change another user's data.
 *
 * Arjun and Riya both have data. Riya is signed in and tries to reach Arjun's entry
 * through every door. Each try must look like "not found", and Arjun's rows must
 * stay exactly the same.
 *
 * GoogleLoginTest checks that the real login gives each person their own user id.
 */
class IsolationTest extends IntegrationTest {

    @Autowired
    DiaryTools tools;

    @Autowired
    ApplicationContext app;

    private long arjun;
    private long riya;
    private long arjunsEntry;

    @BeforeEach
    void riyaIsSignedIn() {
        arjun = createUser("arjun");
        riya = createUser("riya");
        arjunsEntry = insertTask(arjun, "Arjun's secret");
        insertTask(riya, "Riya's task");
        logInOnThisThread(riya);
    }

    // ---------- Door 1: the REST API ----------

    @Test
    void restCannotReadChangeOrDeleteAnotherUsersEntry() throws Exception {
        String before = everythingOf(arjun);
        String url = "/api/me/entries/" + arjunsEntry;

        call(get(url)).andExpect(status().isNotFound());
        call(put(url).content("{\"type\":\"TASK\",\"title\":\"hacked\"}")).andExpect(status().isNotFound());
        call(delete(url)).andExpect(status().isNotFound());

        assertThat(everythingOf(arjun)).isEqualTo(before);
    }

    @Test
    void restAnswersTheSameForAnotherUsersEntryAndAMissingOne() throws Exception {
        // If the two answers differed, Riya could find out which ids exist.
        String others = call(get("/api/me/entries/" + arjunsEntry)).andReturn().getResponse().getContentAsString();
        String missing = call(get("/api/me/entries/999999")).andReturn().getResponse().getContentAsString();

        assertThat(others.replace(String.valueOf(arjunsEntry), "ID")).isEqualTo(missing.replace("999999", "ID"));
    }

    @Test
    void restListsOnlyMyEntries() throws Exception {
        call(get("/api/me/entries")).andExpect(jsonPath("$.entries[*].title", contains("Riya's task")));
        call(get("/api/me/entries?type=TASK")).andExpect(jsonPath("$.entries[*].title", contains("Riya's task")));
    }

    @Test
    void theNextPageHasNobodyElsesEntries() throws Exception {
        call(get("/api/me/entries?size=1")).andExpect(jsonPath("$.hasMore").value(false));
        call(get("/api/me/entries?size=1&page=1")).andExpect(jsonPath("$.entries", empty()));
    }

    @Test
    void restProfileIsMine() throws Exception {
        String before = everythingOf(arjun);

        call(patch("/api/me/profile").content("{\"about\":\"I am Riya\"}")).andExpect(status().isOk());
        call(get("/api/me/profile")).andExpect(jsonPath("$.profile.about").value("I am Riya"));

        assertThat(everythingOf(arjun)).isEqualTo(before);
    }

    // ---------- Door 2: Claude's MCP tools ----------

    interface Attack {
        void run(DiaryTools tools, long arjunsEntry);
    }

    /** One attack per tool. toolsWithoutAnAttackFailTheBuild() checks that none is missing. */
    static final Map<String, Attack> ATTACKS = new TreeMap<>(Map.of(
            "get_entry", (t, id) -> assertNotFound(() -> t.getEntry(id)),
            "update_entry", (t, id) -> assertNotFound(() ->
                    t.updateEntry(id, "hacked", null, null, null, null, null, null, null)),
            "complete_task", (t, id) -> assertNotFound(() -> t.completeTask(id)),
            "delete_entry", (t, id) -> assertNotFound(() -> t.deleteEntry(id)),
            "list_entries", (t, id) -> assertThat(t.listEntries(null, null, null, null).entries())
                    .extracting(EntryResponse::title).containsExactly("Riya's task"),
            "add_entry", (t, id) -> t.addEntry(EntryType.LEARNING, "Riya learned Flyway",
                    null, null, null, null, null, null, null),
            "get_profile", (t, id) -> assertThat(t.getProfile().name()).isEqualTo("riya"),
            "update_profile", (t, id) -> t.updateProfile("Riya", null, "I am Riya",
                    null, null, null, null, null, null, null)));

    static List<String> attackedTools() {
        return List.copyOf(ATTACKS.keySet());
    }

    @ParameterizedTest
    @MethodSource("attackedTools")
    void toolNeverTouchesAnotherUsersData(String tool) {
        String before = everythingOf(arjun);

        ATTACKS.get(tool).run(tools, arjunsEntry);

        assertThat(everythingOf(arjun)).isEqualTo(before);
    }

    @Test
    void toolsWithoutAnAttackFailTheBuild() {
        // Looks at every bean, not only DiaryTools, so a tool added in a new class is found too.
        List<String> realTools = Arrays.stream(app.getBeanDefinitionNames())
                .map(app::getType)
                .filter(Objects::nonNull)
                .map(ClassUtils::getUserClass)
                .distinct()
                .flatMap(type -> Arrays.stream(type.getDeclaredMethods()))
                .filter(m -> m.isAnnotationPresent(McpTool.class))
                .map(m -> m.getAnnotation(McpTool.class).name())
                .toList();

        assertThat(ATTACKS.keySet())
                .as("Every MCP tool needs an attack in ATTACKS")
                .containsExactlyInAnyOrderElementsOf(realTools);
    }

    // ---------- Door 3: the dashboard ----------

    @ParameterizedTest(name = "{0} shows only my entries")
    @ValueSource(strings = {"/dashboard", "/dashboard?show=TASK", "/dashboard?type=TASK", "/dashboard?type=TASK&status=TODO", "/dashboard?type=TASK&page=1"})
    void dashboardShowsOnlyMyEntries(String path) throws Exception {
        String page = call(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(page).doesNotContain("Arjun", "arjun");
        // Two people have one task each. The menu and the calendar must count only mine.
        assertThat(page).contains("class=\"count\">1<").doesNotContain("class=\"count\">2<", "2 entries");
        assertThat(page.contains("Riya&#39;s task")).isEqualTo(!path.endsWith("page=1"));
    }

    @Test
    void dashboardCannotOpenChangeOrDeleteAnotherUsersEntry() throws Exception {
        String before = everythingOf(arjun);
        String url = "/dashboard/entries/" + arjunsEntry;

        String page = call(get(url + "/edit")).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(page).doesNotContain("Arjun");
        mvc.perform(post(url).param("type", "TASK").param("title", "hacked").with(as(riya))).andExpect(status().isNotFound());
        mvc.perform(post(url + "/delete").with(as(riya))).andExpect(status().isNotFound());

        assertThat(everythingOf(arjun)).isEqualTo(before);
    }

    @Test
    void addingByHandIgnoresAUserIdFromTheForm() throws Exception {
        String before = everythingOf(arjun);
        mvc.perform(post("/dashboard/entries").param("type", "DIARY").param("title", "mine")
                .param("userId", String.valueOf(arjun)).param("user.id", String.valueOf(arjun)).with(as(riya)))
                .andExpect(status().is3xxRedirection());

        assertThat(everythingOf(arjun)).isEqualTo(before);
        assertThat(everythingOf(riya)).contains("mine");
    }

    @Test
    void dashboardCannotReopenAnotherUsersTask() throws Exception {
        jdbc.update("UPDATE entries SET status = 'DONE' WHERE id = ?", arjunsEntry);
        String before = everythingOf(arjun);

        call(post("/dashboard/tasks/" + arjunsEntry + "/reopen")).andExpect(status().isNotFound());

        assertThat(everythingOf(arjun)).isEqualTo(before);
    }

    @Test
    void dashboardCannotCompleteAnotherUsersTask() throws Exception {
        String before = everythingOf(arjun);

        String others = call(post("/dashboard/tasks/" + arjunsEntry + "/done")).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String missing = call(post("/dashboard/tasks/999999/done")).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(others).isEqualTo(missing);
        assertThat(everythingOf(arjun)).isEqualTo(before);
    }

    // ---------- helpers ----------

    private static void assertNotFound(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(NotFoundException.class);
    }

    private ResultActions call(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(as(riya)).contentType(MediaType.APPLICATION_JSON));
    }

    private long insertTask(long userId, String title) {
        return jdbc.queryForObject("INSERT INTO entries (user_id, type, title, status) VALUES (?, 'TASK', ?, 'TODO') RETURNING id",
                Long.class, userId, title);
    }

    /** The user's row and all their entries as text, so one comparison catches any change in any column. */
    private String everythingOf(long userId) {
        String user = jdbc.queryForObject("SELECT row_to_json(u)::text FROM users u WHERE id = ?", String.class, userId);
        String entries = jdbc.queryForList("SELECT row_to_json(e)::text FROM entries e WHERE user_id = ? ORDER BY id",
                String.class, userId).stream().collect(Collectors.joining("\n"));
        return user + "\n" + entries;
    }
}
