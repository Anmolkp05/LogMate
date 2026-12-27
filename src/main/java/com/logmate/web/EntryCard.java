package com.logmate.web;

import com.logmate.entry.Entry;
import com.logmate.entry.EntryType;
import com.logmate.entry.TaskStatus;
import com.logmate.user.Profile;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One entry, ready to be shown on the dashboard.
 *
 * "extra" is free-form JSON, so anything can be in it. This class takes out only the two things
 * the page shows (links and bullet points) and skips everything that does not look right.
 */
record EntryCard(Long id, EntryType type, String title, String description, String link, List<String> tags,
                 TaskStatus status, LocalDate date, List<Profile.Link> links, List<String> highlights) {

    static EntryCard from(Entry e) {
        return new EntryCard(e.getId(), e.getType(), e.getTitle(), e.getDescription(), e.getLink(),
                List.copyOf(e.getTags()), e.getStatus(), e.getEntryDate(),
                items(e.getExtra(), "links").stream().map(EntryCard::toLink).filter(Objects::nonNull).toList(),
                items(e.getExtra(), "highlights").stream()
                        .filter(String.class::isInstance).map(String.class::cast).toList());
    }

    /** Only tasks that are not finished get the "Mark done" button. */
    public boolean canBeDone() {
        return type == EntryType.TASK && status != TaskStatus.DONE;
    }

    public boolean isDone() {
        return status == TaskStatus.DONE;
    }

    public String statusLabel() {
        return switch (status) {
            case null -> null;
            case TODO -> "To do";
            case IN_PROGRESS -> "In progress";
            case DONE -> "Done";
        };
    }

    private static List<?> items(Map<String, Object> extra, String key) {
        return extra.get(key) instanceof List<?> list ? list : List.of();
    }

    /** The REST API does not check links inside "extra", so a "javascript:" address must be stopped here. */
    private static Profile.Link toLink(Object item) {
        return item instanceof Map<?, ?> map
                && map.get("label") instanceof String label && !label.isBlank()
                && map.get("url") instanceof String url && url.matches("(?i)" + Profile.WEB_URL)
                ? new Profile.Link(label, url) : null;
    }
}
