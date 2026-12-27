package com.logmate.web;

import com.logmate.common.BadRequestException;
import com.logmate.entry.Entry;
import com.logmate.entry.EntryDtos.EntryRequest;
import com.logmate.entry.EntryType;
import com.logmate.entry.TaskStatus;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * What a person typed into the "add" or "edit" form, before any check.
 *
 * Everything a person types is plain text here, even the date. So if something is wrong,
 * the page can show the form again with exactly what they typed, and nothing is lost.
 */
record EntryForm(EntryType type, String title, String description, String link, String tags,
                 String date, TaskStatus status) {

    static EntryForm from(Entry e) {
        return new EntryForm(e.getType(), e.getTitle(), e.getDescription(), e.getLink(),
                String.join(", ", e.getTags()), e.getEntryDate().toString(), e.getStatus());
    }

    /** The same request that the REST API and Claude send, so EntryService checks all three alike. */
    EntryRequest toRequest(Map<String, Object> extra) {
        return new EntryRequest(type, title, blankToNull(description), blankToNull(link), tagList(), status,
                parseDate(), extra);
    }

    /** "java, spring boot" and "#java #dsa" both work. */
    private List<String> tagList() {
        return tags == null ? List.of() : Arrays.stream(tags.split(",|\\s+(?=#)"))
                .map(tag -> tag.strip().replaceFirst("^#+", "").strip())
                .filter(tag -> !tag.isEmpty()).toList();
    }

    private LocalDate parseDate() {
        try {
            return blankToNull(date) == null ? null : LocalDate.parse(date.strip());   // null means today
        } catch (DateTimeParseException ex) {
            throw new BadRequestException("date: must look like 2026-12-27");
        }
    }

    /** Browsers send an empty field as "", and a new line as two characters. */
    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip().replace("\r\n", "\n");
    }
}
