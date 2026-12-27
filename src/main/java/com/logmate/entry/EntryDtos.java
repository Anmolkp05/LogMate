package com.logmate.entry;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Slice;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DTOs = what goes in and out of the API. We never expose the JPA entity directly,
 * so the database shape and the API shape can change independently.
 */
public final class EntryDtos {

    private EntryDtos() {}

    public record EntryRequest(
            @NotNull EntryType type,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 5000) String description,
            // Only real web links. Blocks "javascript:..." links, which would run code
            // in the browser when someone clicks them on the dashboard (an XSS attack).
            @Size(max = 500)
            @Pattern(regexp = "^https?://\\S+$", flags = Pattern.Flag.CASE_INSENSITIVE,
                     message = "must be a web address starting with http:// or https://")
            String link,
            @Size(max = 20) List<@NotBlank @Size(max = 40) String> tags,
            TaskStatus status,
            LocalDate entryDate,
            @Size(max = 50) Map<String, Object> extra) {}

    /**
     * Which entries to list, and which page of them. Everything is optional:
     * no type or status means "all", and no page or size means the first 20.
     */
    public record EntryQuery(
            EntryType type,
            TaskStatus status,
            @Min(0) @Max(MAX_PAGE) Integer page,
            @Min(1) @Max(MAX_SIZE) Integer size) {

        static final int DEFAULT_SIZE = 20;
        static final int MAX_SIZE = 50;
        /** Even with one entry per page, nobody has more pages than entries. */
        static final int MAX_PAGE = EntryService.MAX_ENTRIES;

        public EntryQuery {
            page = page == null ? 0 : page;
            size = size == null ? DEFAULT_SIZE : size;
        }
    }

    /** One page of a list. hasMore tells the caller (often Claude) to ask for page + 1. */
    public record EntryPage(List<EntryResponse> entries, int page, int size, boolean hasMore) {

        public static EntryPage from(Slice<Entry> slice) {
            return new EntryPage(slice.stream().map(EntryResponse::from).toList(),
                    slice.getNumber(), slice.getSize(), slice.hasNext());
        }
    }

    public record EntryResponse(
            Long id,
            EntryType type,
            String title,
            String description,
            String link,
            List<String> tags,
            TaskStatus status,
            LocalDate entryDate,
            Map<String, Object> extra,
            Instant createdAt,
            Instant updatedAt) {

        public static EntryResponse from(Entry e) {
            return new EntryResponse(e.getId(), e.getType(), e.getTitle(), e.getDescription(),
                    e.getLink(), List.copyOf(e.getTags()), e.getStatus(),
                    e.getEntryDate(), readOnlyCopy(e.getExtra()), e.getCreatedAt(), e.getUpdatedAt());
        }

        /**
         * Map.copyOf() would crash on JSON nulls like {"github": null}, so we copy
         * into a LinkedHashMap (allows nulls, keeps key order) and wrap it read-only.
         */
        private static Map<String, Object> readOnlyCopy(Map<String, Object> extra) {
            return extra == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(extra));
        }
    }
}
