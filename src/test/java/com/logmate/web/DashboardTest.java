package com.logmate.web;

import com.logmate.support.IntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The pages a person sees after the login. IsolationTest checks that they show only their own data. */
class DashboardTest extends IntegrationTest {

    @BeforeEach
    void setUp() {
        createOwner();
    }

    // ---------- overview ----------

    @Test
    void anEmptyDiaryOpens() throws Exception {
        assertThat(open("/dashboard")).contains(", Anmol</span>", "Tester", "Nothing here yet", "<b>0 days</b>", "<b>0 entries</b>", "<b>0 open</b>", "No open tasks", "What did you do today?", "not connected")
                .doesNotContain("My details", "Undo");
    }

    @Test
    void showsStartedTasksFirstAndHidesFinishedOnes() throws Exception {
        insert("TASK", "finished", "DONE");
        insert("TASK", "started", "IN_PROGRESS");
        for (int i = 1; i <= 6; i++) {
            insert("TASK", "todo " + i, "TODO");
        }
        assertThat(openTasks(open("/dashboard"))).containsExactly("started", "todo 6", "todo 5", "todo 4", "todo 3");
    }

    @Test
    void theTimelineShowsTheNewestEightWithoutOpenTasks() throws Exception {
        insert("TASK", "open", "TODO");
        for (String type : List.of("ACHIEVEMENT", "PROJECT", "LEARNING", "DIARY")) {
            insert(type, type + "1", null);
            insert(type, type + "2", null);
        }
        insert("TASK", "finished", "DONE");
        assertThat(timeline(open("/dashboard"))).containsExactly("finished", "DIARY2", "DIARY1", "LEARNING2", "LEARNING1",
                "PROJECT2", "PROJECT1", "ACHIEVEMENT2");
    }

    @Test
    void theTimelineCanShowOneType() throws Exception {
        insert("TASK", "open", "TODO");
        insert("TASK", "finished", "DONE");
        insert("DIARY", "a day", null);
        assertThat(timeline(open("/dashboard?show=TASK"))).containsExactly("finished");
        assertThat(timeline(open("/dashboard?show=DIARY"))).containsExactly("a day");
        assertThat(open("/dashboard?show=PROJECT")).contains("shows up here", "href=\"/dashboard?type=PROJECT\">Open the full list");
    }

    @ParameterizedTest(name = "at {0}:00 it says {1}")
    @CsvSource({"4,Good evening", "5,Good morning", "11,Good morning", "12,Good afternoon", "16,Good afternoon", "17,Good evening"})
    void greetsByTheTimeOfDay(int hour, String greeting) {
        assertThat(DashboardController.greeting(hour)).isEqualTo(greeting);
    }

    @Test
    void showsMyDetails() throws Exception {
        jdbc.update("""
                UPDATE users SET profile = '{"about":"I like Java","location":"Jorhat",
                  "links":[{"label":"GitHub","url":"https://github.com/x"}],
                  "skills":[{"category":"Backend","items":["Spring","SQL"]}],
                  "education":[{"institution":"My University","degree":"BTech"}],
                  "highlights":[{"value":"150+","label":"Problems solved"}]}'""");
        assertThat(open("/dashboard")).contains("My details", "I like Java", "Jorhat", "href=\"https://github.com/x\"",
                "Spring, SQL", "My University", "BTech", "150+", "Problems solved");
    }

    // ---------- tabs ----------

    @ParameterizedTest
    @EnumSource(Tab.class)
    void everyTabShowsOnlyItsOwnType(Tab tab) throws Exception {
        assertThat(open("/dashboard?type=" + tab.getType())).contains("Nothing here yet");
        for (Tab each : Tab.values()) {
            insert(each.getType().name(), "a " + each, each == Tab.TASKS ? "TODO" : null);
        }
        assertThat(titles(open("/dashboard?type=" + tab.getType()))).containsExactly("a " + tab);
    }

    @Test
    void tasksCanBeFilteredByStatus() throws Exception {
        insert("TASK", "finished", "DONE");
        insert("TASK", "started", "IN_PROGRESS");
        assertThat(titles(open("/dashboard?type=TASK"))).containsExactly("started", "finished");
        assertThat(titles(open("/dashboard?type=TASK&status=DONE"))).containsExactly("finished");
        assertThat(open("/dashboard?type=TASK&status=TODO")).contains("Nothing here.");
    }

    @Test
    void longListsComeInPages() throws Exception {
        for (int i = 1; i <= 21; i++) {
            insert("TASK", "t" + i, "TODO");
        }
        String first = open("/dashboard?type=TASK&status=TODO");
        assertThat(titles(first)).hasSize(20);
        assertThat(first).contains("Older").doesNotContain("Newer");

        // Follow the real link, so a wrong address in it fails the test.
        String second = open(find(first, "href=\"([^\"]+)\">Older").replace("&amp;", "&"));
        assertThat(titles(second)).containsExactly("t1");
        assertThat(second).contains("Newer", "Page 2").doesNotContain("Older");
    }

    @ParameterizedTest(name = "{0} gives a page, not JSON")
    @ValueSource(strings = {"show=NOPE", "type=NOPE", "type=TASK&status=NOPE", "type=TASK&page=-1", "type=TASK&page=x"})
    void aWrongAddressGivesAReadablePage(String query) throws Exception {
        mvc.perform(get("/dashboard?" + query).with(owner())).andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString("Back to my diary")));
    }

    // ---------- mark done ----------

    @Test
    void theButtonOnThePageMarksATaskDone() throws Exception {
        long id = insert("TASK", "revise graphs", "TODO");
        long other = insert("TASK", "another", "TODO");

        // Like a browser: only what the page itself contains is sent back, and no JavaScript adds a header.
        MockHttpServletResponse page = mvc.perform(get("/dashboard").with(user(String.valueOf(ownerId))))
                .andReturn().getResponse();
        Cookie csrfCookie = page.getCookie("XSRF-TOKEN");
        String csrf = find(page.getContentAsString(), "name=\"_csrf\" value=\"([^\"]+)\"");
        assertThat(page.getContentAsString()).contains("action=\"/dashboard/tasks/" + id + "/done\"");

        mvc.perform(post("/dashboard/tasks/" + id + "/done").with(user(String.valueOf(ownerId)))
                        .cookie(csrfCookie).param("_csrf", csrf))
                .andExpect(redirectedUrl("/dashboard"));

        assertThat(statusOf(id)).isEqualTo("DONE");
        assertThat(statusOf(other)).isEqualTo("TODO");
        assertThat(openTasks(open("/dashboard"))).containsExactly("another");
    }

    @Test
    void markingDoneReturnsToTheSameTab() throws Exception {
        long id = insert("TASK", "x", "TODO");
        assertThat(open("/dashboard?type=TASK&status=TODO")).contains("name=\"type\" value=\"TASK\"", "name=\"status\" value=\"TODO\"");
        mvc.perform(post("/dashboard/tasks/" + id + "/done").param("type", "TASK").param("status", "TODO").param("page", "1")
                .with(owner())).andExpect(redirectedUrl("/dashboard?type=TASK&status=TODO&page=1"));
    }

    @Test
    void aSecondClickIsHarmless() throws Exception {
        long id = insert("TASK", "x", "DONE");
        mvc.perform(post("/dashboard/tasks/" + id + "/done").with(owner())).andExpect(redirectedUrl("/dashboard"))
                .andExpect(flash().attributeCount(0));   // no Undo, because nothing changed
        assertThat(open("/dashboard?type=TASK")).contains("Done", "Reopen: x").doesNotContain("Mark done");
    }

    // ---------- undo ----------

    @ParameterizedTest
    @ValueSource(strings = {"TODO", "IN_PROGRESS"})
    void undoBringsBackTheOldStatus(String before) throws Exception {
        long id = insert("TASK", "revise <graphs>", before);
        Cookie session = mvc.perform(post("/dashboard/tasks/" + id + "/done").with(owner()))
                .andReturn().getResponse().getCookie("SESSION");

        // The message waits in the session (in PostgreSQL) for the next page, so send the cookie like a browser.
        String next = mvc.perform(get("/dashboard").cookie(session).with(owner()))
                .andReturn().getResponse().getContentAsString();
        assertThat(next).contains("Done: <strong>revise &lt;graphs&gt;", "action=\"/dashboard/tasks/" + id + "/reopen\"");
        String to = find(next, "name=\"to\" value=\"([^\"]+)\"");

        mvc.perform(post("/dashboard/tasks/" + id + "/reopen").param("to", to).with(owner()))
                .andExpect(redirectedUrl("/dashboard"));
        assertThat(statusOf(id)).isEqualTo(before);
        mvc.perform(get("/dashboard").cookie(session).with(owner()))
                .andExpect(content().string(not(containsString("Undo"))));   // it is shown only once
    }

    @Test
    void theTickOfAFinishedTaskReopensIt() throws Exception {
        long id = insert("TASK", "x", "DONE");
        mvc.perform(post("/dashboard/tasks/" + id + "/reopen").param("type", "TASK").with(owner()))
                .andExpect(redirectedUrl("/dashboard?type=TASK"));
        assertThat(statusOf(id)).isEqualTo("TODO");
    }

    @Test
    void reopenChecksItsInput() throws Exception {
        long id = insert("TASK", "x", "DONE");
        long note = insert("DIARY", "a day", null);
        String url = "/dashboard/tasks/" + id + "/reopen";
        mvc.perform(post(url).param("to", "DONE").with(owner())).andExpect(status().isBadRequest());
        mvc.perform(post(url).param("to", "NOPE").with(owner())).andExpect(status().isBadRequest());
        mvc.perform(post(url).with(user(String.valueOf(ownerId)))).andExpect(status().isForbidden());   // no CSRF token
        mvc.perform(post("/dashboard/tasks/" + note + "/reopen").with(owner())).andExpect(status().isBadRequest());
        assertThat(statusOf(id)).isEqualTo("DONE");
    }

    // ---------- add, edit and delete by hand ----------

    @Test
    void addsAnEntryWithTheFormOnThePage() throws Exception {
        MockHttpServletResponse page = mvc.perform(get("/dashboard").with(user(String.valueOf(ownerId))))
                .andReturn().getResponse();
        String csrf = find(page.getContentAsString(), "name=\"_csrf\" value=\"([^\"]+)\"");
        assertThat(page.getContentAsString()).contains("action=\"/dashboard/entries\"");

        var answer = mvc.perform(post("/dashboard/entries").with(user(String.valueOf(ownerId)))
                        .cookie(page.getCookie("XSRF-TOKEN")).param("_csrf", csrf)
                        .param("type", "LEARNING").param("title", " Heaps ").param("description", "line 1\r\nline 2")
                        .param("tags", "#Java #dsa, spring boot,, dsa").param("link", "https://example.com").param("date", "2026-12-01"))
                .andExpect(redirectedUrl("/dashboard")).andReturn().getResponse();

        assertThat(jdbc.queryForObject("""
                SELECT concat_ws('|', user_id, type, title, description, tags, link, entry_date, status) FROM entries""", String.class))
                .isEqualTo(ownerId + "|LEARNING|Heaps|line 1\nline 2|{java,dsa,\"spring boot\"}|https://example.com|2026-12-01");
        mvc.perform(get("/dashboard").cookie(answer.getCookie("SESSION")).with(owner()))
                .andExpect(content().string(containsString("Added: Heaps")));
    }

    @Test
    void onlyATitleIsNeeded() throws Exception {
        // A browser sends the other fields as empty text.
        mvc.perform(post("/dashboard/entries").param("type", "TASK").param("back", "TASK").param("title", "x")
                        .param("description", "").param("tags", "").param("link", "").param("date", "").with(owner()))
                .andExpect(redirectedUrl("/dashboard?type=TASK"));
        assertThat(jdbc.queryForObject("""
                SELECT status = 'TODO' AND entry_date = CURRENT_DATE AND description IS NULL AND link IS NULL AND tags = '{}'
                FROM entries""", Boolean.class)).isTrue();
    }

    @ParameterizedTest(name = "{0}={1}")
    @CsvSource({"title,' '", "link,javascript:alert(1)", "date,tomorrow"})
    void aMistakeShowsTheFormAgainWithWhatWasTyped(String field, String wrong) throws Exception {
        long id = insert("TASK", "old", "TODO");
        for (String url : List.of("/dashboard/entries", "/dashboard/entries/" + id)) {
            var request = post(url).param("type", "TASK").param("description", "my <long> text").param(field, wrong);
            if (!field.equals("title")) {
                request.param("title", "my title");
            }
            mvc.perform(request.with(owner())).andExpect(status().isBadRequest())
                    .andExpect(content().string(containsString("again. " + field + ": ")))
                    .andExpect(content().string(containsString("my &lt;long&gt; text")));
        }
        assertThat(jdbc.queryForList("SELECT title FROM entries", String.class)).containsExactly("old");
    }

    @Test
    void anUnknownTypeGivesAReadablePage() throws Exception {
        for (String type : List.of("NOPE", "")) {
            mvc.perform(post("/dashboard/entries").param("type", type).param("title", "x").with(owner()))
                    .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("text/html"));
        }
    }

    @Test
    void editingKeepsWhatTheFormDoesNotShow() throws Exception {
        long id = insert("TASK", "old \"name\"", "IN_PROGRESS");
        jdbc.update("UPDATE entries SET extra = '{\"highlights\":[\"Fast\"]}', tags = '{a,b c}', entry_date = '2026-01-02'");
        assertThat(open("/dashboard?type=TASK")).contains("href=\"/dashboard/entries/" + id + "/edit\"");
        assertThat(open("/dashboard/entries/" + id + "/edit")).contains("old &quot;name&quot;", "a, b c", "2026-01-02",
                "value=\"IN_PROGRESS\" selected");

        mvc.perform(post("/dashboard/entries/" + id).param("type", "TASK").param("title", "new").param("status", "DONE")
                .param("date", "2026-01-02").with(owner())).andExpect(redirectedUrl("/dashboard?type=TASK"));

        assertThat(jdbc.queryForObject("SELECT concat_ws('|', title, status, entry_date, extra) FROM entries", String.class))
                .isEqualTo("new|DONE|2026-01-02|{\"highlights\": [\"Fast\"]}");
    }

    @Test
    void deletesOnlyThisEntry() throws Exception {
        long id = insert("DIARY", "a", null);
        insert("DIARY", "b", null);
        mvc.perform(post("/dashboard/entries/" + id + "/delete").with(owner())).andExpect(redirectedUrl("/dashboard?type=DIARY"));
        assertThat(titles(open("/dashboard?type=DIARY"))).containsExactly("b");
    }

    @Test
    void writingByHandNeedsACsrfToken() throws Exception {
        long id = insert("DIARY", "a", null);
        for (String url : List.of("/dashboard/entries", "/dashboard/entries/" + id, "/dashboard/entries/" + id + "/delete")) {
            mvc.perform(post(url).param("type", "DIARY").param("title", "x").with(user(String.valueOf(ownerId))))
                    .andExpect(status().isForbidden());
        }
        assertThat(titles(open("/dashboard"))).containsExactly("a");
    }

    // ---------- menu numbers and calendar ----------

    @Test
    void theMenuCountsOpenTasksOnly() throws Exception {
        insert("TASK", "a", "TODO");
        insert("TASK", "b", "IN_PROGRESS");
        insert("TASK", "c", "DONE");
        insert("DIARY", "d", null);
        String page = open("/dashboard?type=PROJECT");
        assertThat(Pattern.compile("class=\"count\">(\\d+)<").matcher(page).results().map(m -> m.group(1)))
                .containsExactly("2", "1");
    }

    @Test
    void theCalendarCountsEntriesPerDay() throws Exception {
        insert("DIARY", "a", null);
        insert("TASK", "b", "DONE");
        insert("DIARY", "too old", null);
        jdbc.update("UPDATE entries SET entry_date = CURRENT_DATE - 400 WHERE title = 'too old'");
        String page = open("/dashboard");
        assertThat(page).contains("2 entries in the last 26 weeks");
        assertThat(Pattern.compile("title=\"[^\"]*: 2\"").matcher(page).results()).hasSize(1);   // both on one square
    }

    @Test
    void onlyTasksCanBeDoneAndOnlyIfTheyExist() throws Exception {
        long note = insert("DIARY", "a day", null);
        assertThat(open("/dashboard?type=DIARY")).doesNotContain("Mark done");
        mvc.perform(post("/dashboard/tasks/" + note + "/done").with(owner())).andExpect(status().isBadRequest());
        mvc.perform(post("/dashboard/tasks/999/done").with(owner())).andExpect(status().isNotFound())
                .andExpect(content().string(containsString("does not exist any more")));
    }

    @Test
    void markingDoneNeedsALoginAndACsrfToken() throws Exception {
        long id = insert("TASK", "x", "TODO");
        mvc.perform(post("/dashboard/tasks/" + id + "/done").with(user(String.valueOf(ownerId)))).andExpect(status().isForbidden());
        mvc.perform(post("/dashboard/tasks/" + id + "/done").with(csrfToken())).andExpect(redirectedUrl("/"));
        assertThat(statusOf(id)).isEqualTo("TODO");
    }

    // ---------- text and links written by people and by Claude ----------

    @Test
    void textNeverBecomesHtml() throws Exception {
        jdbc.update("""
                INSERT INTO entries (user_id, type, title, description, tags, extra)
                VALUES (?, 'PROJECT', '<script>t</script>', '<script>d</script>', '{<script>}', '{"highlights":["<script>h</script>"]}')""", ownerId);
        assertThat(open("/dashboard?type=PROJECT")).contains("&lt;script&gt;t", "&lt;script&gt;d", "&lt;script&gt;h")
                .doesNotContain("<script");
    }

    @Test
    void showsExtraLinksAndPointsButSkipsWhatLooksWrong() throws Exception {
        jdbc.update("""
                INSERT INTO entries (user_id, type, title, link, extra) VALUES (?, 'PROJECT', 'app', 'https://main.example', '
                  {"links":[{"label":"Demo","url":"https://demo.example"},{"label":"Bad","url":"javascript:alert(1)"},
                            {"label":"No url"},{"url":"https://nolabel.example"},{"label":5,"url":6},"text",null],
                   "highlights":["Fast",7,null], "stars":5}')""", ownerId);
        insert("PROJECT", "other", null);
        jdbc.update("UPDATE entries SET extra = '{\"links\":\"text\",\"highlights\":{\"a\":1}}' WHERE title = 'other'");

        assertThat(open("/dashboard?type=PROJECT"))
                .contains("href=\"https://main.example\"", "href=\"https://demo.example\"", "Demo", "<li>Fast</li>")
                .doesNotContain("javascript:", "Bad", "No url", "nolabel");
    }

    // ---------- helpers ----------

    private String open(String path) throws Exception {
        return mvc.perform(get(path).with(owner())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private long insert(String type, String title, String status) {
        return jdbc.queryForObject("INSERT INTO entries (user_id, type, title, status) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, ownerId, type, title, status);
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM entries WHERE id = ?", String.class, id);
    }

    private static List<String> openTasks(String overview) {
        return titles(overview.substring(overview.indexOf("Open tasks</h2>")));
    }

    private static List<String> timeline(String overview) {
        return titles(overview.substring(0, overview.indexOf("Open tasks</h2>")));
    }

    private static List<String> titles(String html) {
        return Pattern.compile("<h3>([^<]*)</h3>").matcher(html).results().map(m -> m.group(1)).toList();
    }

    private static String find(String html, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(html);
        assertThat(matcher.find()).as("%s in %s", regex, html).isTrue();
        return matcher.group(1);
    }
}
