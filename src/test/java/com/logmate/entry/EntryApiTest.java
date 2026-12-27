package com.logmate.entry;

import com.logmate.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The owner API (/api/me/entries): create, read, update, delete and every rule around them. */
class EntryApiTest extends IntegrationTest {

    private static final String BASE = "/api/me/entries";

    @BeforeEach
    void setUp() {
        createOwner();
    }

    private ResultActions post(String json) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(BASE)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions put(long id, String json) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(BASE + "/" + id)
                .with(owner())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions getPath(String path) throws Exception {
        return mvc.perform(get(path).with(owner()));
    }

    private long createdId(String json) throws Exception {
        String body = post(json).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    @Nested
    class Create {

        @Test
        void createsAProjectWithAllFields() throws Exception {
            post("""
                    {"type":"PROJECT","title":"  My Project  ","description":"Diary via Claude",
                     "link":"https://github.com/example/my-project","tags":["Java"," Spring ","java"],
                     "entryDate":"2026-12-01","extra":{"stars":5,"stack":["boot","pg"]}}""")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").isNumber())
                    .andExpect(jsonPath("$.title").value("My Project"))            // trimmed
                    .andExpect(jsonPath("$.tags", contains("java", "spring")))   // trimmed, lowercased, duplicates removed
                    .andExpect(jsonPath("$.entryDate").value("2026-12-01"))
                    .andExpect(jsonPath("$.status").doesNotExist())
                    .andExpect(jsonPath("$.extra.stars").value(5))
                    .andExpect(jsonPath("$.extra.stack", contains("boot", "pg")));
        }

        @Test
        void appliesSafeDefaults() throws Exception {
            post("{\"type\":\"LEARNING\",\"title\":\"Binary search\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.entryDate").value(LocalDate.now().toString()))
                    .andExpect(jsonPath("$.tags", empty()))
                    .andExpect(jsonPath("$.extra").isMap());
        }

        @Test
        void taskGetsTodoStatusByDefault() throws Exception {
            post("{\"type\":\"TASK\",\"title\":\"Revise graphs\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("TODO"));
        }

        @Test
        void statusIsRejectedForNonTasks() throws Exception {
            post("{\"type\":\"PROJECT\",\"title\":\"X\",\"status\":\"DONE\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("only allowed for TASK")));
        }

        @Test
        void createsADiaryNoteAndFindsItByType() throws Exception {
            createdId("{\"type\":\"TASK\",\"title\":\"Revise graphs\"}");
            post("{\"type\":\"DIARY\",\"title\":\"A good day\",\"description\":\"I solved my first hard problem\"}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.type").value("DIARY"))
                    .andExpect(jsonPath("$.status").doesNotExist());

            getPath(BASE + "?type=DIARY").andExpect(jsonPath("$.entries[*].title", contains("A good day")));
        }

        @Test
        void aDiaryNoteCanNotBeDone() throws Exception {
            post("{\"type\":\"DIARY\",\"title\":\"A good day\",\"status\":\"DONE\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("only allowed for TASK")));
        }

        @Test
        void extraMayContainJsonNulls() throws Exception {
            // Used to crash with a 500 (Map.copyOf does not allow nulls).
            post("{\"type\":\"PROJECT\",\"title\":\"X\",\"extra\":{\"demo\":null,\"nested\":{\"a\":null}}}")
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.extra", hasKey("demo")));
        }
    }

    @Nested
    class Validation {

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "{\"title\":\"no type\"}",
                "{\"type\":\"PROJECT\"}",
                "{\"type\":\"PROJECT\",\"title\":\"   \"}",
                "{\"type\":\"PROJECT\",\"title\":\"x\",\"tags\":[\"\"]}",
                "{\"type\":\"PROJECT\",\"title\":\"x\",\"tags\":[null]}",
                "{\"type\":\"PROJECT\",\"title\":\"x\",\"link\":\"javascript:alert(1)\"}",
                "{\"type\":\"PROJECT\",\"title\":\"x\",\"link\":\"JAVASCRIPT:alert(1)\"}",
                "{\"type\":\"PROJECT\",\"title\":\"x\",\"link\":\"data:text/html,<script>\"}",
                "{\"type\":\"PROJECT\",\"title\":\"x\",\"link\":\"github.com/no-scheme\"}",
                "{\"type\":\"PROJECT\",\"title\":\"x\",\"link\":\"https://has space.com\"}",
        })
        void rejectsInvalidInput(String json) throws Exception {
            post(json).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.detail").isNotEmpty());
        }

        @Test
        void titleLimitIs200Characters() throws Exception {
            post("{\"type\":\"PROJECT\",\"title\":\"" + "a".repeat(200) + "\"}").andExpect(status().isCreated());
            post("{\"type\":\"PROJECT\",\"title\":\"" + "a".repeat(201) + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("title")));
        }

        @Test
        void atMost20Tags() throws Exception {
            String tags = String.join(",", java.util.stream.IntStream.range(0, 21).mapToObj(i -> "\"t" + i + "\"").toList());
            post("{\"type\":\"PROJECT\",\"title\":\"x\",\"tags\":[" + tags + "]}").andExpect(status().isBadRequest());
        }

        @Test
        void tagLongerThan40IsRejected() throws Exception {
            post("{\"type\":\"PROJECT\",\"title\":\"x\",\"tags\":[\"" + "t".repeat(41) + "\"]}").andExpect(status().isBadRequest());
        }

        @Test
        void extraIsLimitedTo10000Characters() throws Exception {
            // {"note":"..."} is 11 characters around the text.
            String fits = "{\"type\":\"PROJECT\",\"title\":\"x\",\"extra\":{\"note\":\"" + "a".repeat(9_989) + "\"}}";
            String tooLong = fits.replace("aaa\"", "aaaa\"");
            long id = createdId(fits);

            post(tooLong).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("extra")));
            put(id, tooLong).andExpect(status().isBadRequest());
        }

        @Test
        void atMost5000EntriesPerPerson() throws Exception {
            String fill = """
                    INSERT INTO entries (user_id, type, title)
                    SELECT ?, 'LEARNING', n::text FROM generate_series(1, ?) n""";
            jdbc.update(fill, createUser("Riya"), 5000);   // someone else's entries don't count
            jdbc.update(fill, ownerId, 4999);
            String json = "{\"type\":\"LEARNING\",\"title\":\"x\"}";

            long last = createdId(json);
            post(json).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString("5000")));

            // A full diary can still be changed, and deleting makes room again.
            put(last, json).andExpect(status().isOk());
            mvc.perform(delete(BASE + "/" + last).with(owner())).andExpect(status().isNoContent());
            post(json).andExpect(status().isCreated());
        }

        @Test
        void unknownTypeIsA400NotA500() throws Exception {
            post("{\"type\":\"HOBBY\",\"title\":\"x\"}").andExpect(status().isBadRequest());
        }

        @Test
        void malformedJsonIsA400() throws Exception {
            post("{\"type\":\"PROJECT\",").andExpect(status().isBadRequest());
        }

        @Test
        void badDateIsA400() throws Exception {
            post("{\"type\":\"PROJECT\",\"title\":\"x\",\"entryDate\":\"19-12-2026\"}").andExpect(status().isBadRequest());
        }

        @Test
        void wrongTypeFilterIsA400() throws Exception {
            getPath(BASE + "?type=NOPE").andExpect(status().isBadRequest());
        }

        @Test
        void nonNumericIdIsA400() throws Exception {
            getPath(BASE + "/abc").andExpect(status().isBadRequest());
        }

        @Test
        void errorsNeverLeakStackTracesOrSql() throws Exception {
            post("{\"type\":\"PROJECT\",").andExpect(status().isBadRequest())
                    .andExpect(content().string(not(containsString("Exception"))))
                    .andExpect(content().string(not(containsString("at com."))));
        }
    }

    @Nested
    class Pages {

        /** Titles "1" to "count", all on the same date, because that is where a bad order would show. */
        private void insertTasks(int count) {
            jdbc.update("""
                    INSERT INTO entries (user_id, type, title, status, entry_date)
                    SELECT ?, 'TASK', n::text, 'TODO', '2026-01-01' FROM generate_series(1, ?) n""", ownerId, count);
        }

        @Test
        void givesTwentyByDefault() throws Exception {
            insertTasks(21);
            getPath(BASE).andExpect(status().isOk())
                    .andExpect(jsonPath("$.entries", hasSize(20)))
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.hasMore").value(true));
        }

        @Test
        void everyEntryIsOnExactlyOnePage() throws Exception {
            insertTasks(5);
            getPath(BASE + "?size=2").andExpect(jsonPath("$.entries[*].title", contains("5", "4")))
                    .andExpect(jsonPath("$.hasMore").value(true));
            getPath(BASE + "?size=2&page=1").andExpect(jsonPath("$.entries[*].title", contains("3", "2")))
                    .andExpect(jsonPath("$.hasMore").value(true));
            getPath(BASE + "?size=2&page=2").andExpect(jsonPath("$.entries[*].title", contains("1")))
                    .andExpect(jsonPath("$.hasMore").value(false));
        }

        @Test
        void aFullLastPageHasNoMore() throws Exception {
            insertTasks(4);
            getPath(BASE + "?size=2&page=1").andExpect(jsonPath("$.entries", hasSize(2)))
                    .andExpect(jsonPath("$.hasMore").value(false));
        }

        @Test
        void aPageAfterTheEndIsEmpty() throws Exception {
            insertTasks(1);
            getPath(BASE + "?page=7").andExpect(status().isOk())
                    .andExpect(jsonPath("$.entries", empty()))
                    .andExpect(jsonPath("$.hasMore").value(false));
        }

        @Test
        void filtersBeforeCuttingIntoPages() throws Exception {
            // The done task is the oldest. If Java filtered after reading a page, page 0 would be empty.
            createdId("{\"type\":\"TASK\",\"title\":\"done one\",\"status\":\"DONE\",\"entryDate\":\"2025-01-01\"}");
            insertTasks(3);
            getPath(BASE + "?status=DONE&size=2").andExpect(jsonPath("$.entries[*].title", contains("done one")))
                    .andExpect(jsonPath("$.hasMore").value(false));
        }

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {"page=-1", "page=5001", "page=99999999999", "page=x", "size=0", "size=51", "status=NOPE"})
        void rejectsBadPages(String query) throws Exception {
            getPath(BASE + "?" + query).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value(containsString(query.split("=")[0])));
        }
    }

    @Nested
    class ReadUpdateDelete {

        @Test
        void listsNewestFirstAndFiltersByType() throws Exception {
            createdId("{\"type\":\"PROJECT\",\"title\":\"old\",\"entryDate\":\"2025-01-01\"}");
            createdId("{\"type\":\"PROJECT\",\"title\":\"new\",\"entryDate\":\"2026-06-01\"}");
            createdId("{\"type\":\"TASK\",\"title\":\"task\",\"entryDate\":\"2026-01-01\"}");

            getPath(BASE).andExpect(status().isOk())
                    .andExpect(jsonPath("$.entries[*].title", contains("new", "task", "old")));
            getPath(BASE + "?type=PROJECT").andExpect(jsonPath("$.entries[*].title", contains("new", "old")));
        }

        @Test
        void sameDateIsOrderedByNewestId() throws Exception {
            createdId("{\"type\":\"LEARNING\",\"title\":\"first\",\"entryDate\":\"2026-01-01\"}");
            createdId("{\"type\":\"LEARNING\",\"title\":\"second\",\"entryDate\":\"2026-01-01\"}");
            getPath(BASE).andExpect(jsonPath("$.entries[*].title", contains("second", "first")));
        }

        @Test
        void getsOneEntry() throws Exception {
            long id = createdId("{\"type\":\"PROJECT\",\"title\":\"one\"}");
            getPath(BASE + "/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("one"));
        }

        @Test
        void missingEntryIs404() throws Exception {
            getPath(BASE + "/9999").andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("Entry 9999 not found"));
        }

        @Test
        void updateReplacesTheEntry() throws Exception {
            long id = createdId("{\"type\":\"PROJECT\",\"title\":\"v1\",\"tags\":[\"a\"]}");
            put(id, "{\"type\":\"PROJECT\",\"title\":\"v2\",\"tags\":[\"b\"]}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title").value("v2"))
                    .andExpect(jsonPath("$.tags", contains("b")));
        }

        @Test
        void updateCanTurnAProjectIntoATask() throws Exception {
            long id = createdId("{\"type\":\"PROJECT\",\"title\":\"x\"}");
            put(id, "{\"type\":\"TASK\",\"title\":\"x\"}").andExpect(jsonPath("$.status").value("TODO"));
        }

        @Test
        void updateValidatesToo() throws Exception {
            long id = createdId("{\"type\":\"PROJECT\",\"title\":\"x\"}");
            put(id, "{\"type\":\"PROJECT\",\"title\":\"\"}").andExpect(status().isBadRequest());
        }

        @Test
        void updateOfMissingEntryIs404() throws Exception {
            put(424242, "{\"type\":\"PROJECT\",\"title\":\"x\"}").andExpect(status().isNotFound());
        }

        @Test
        void deleteRemovesTheEntry() throws Exception {
            long id = createdId("{\"type\":\"PROJECT\",\"title\":\"bye\"}");
            mvc.perform(delete(BASE + "/" + id).with(owner()))
                    .andExpect(status().isNoContent());
            getPath(BASE + "/" + id).andExpect(status().isNotFound());
            mvc.perform(delete(BASE + "/" + id).with(owner()))
                    .andExpect(status().isNotFound());
        }
    }
}
