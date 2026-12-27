package com.logmate.entry;

import com.logmate.common.BadRequestException;
import com.logmate.common.NotFoundException;
import com.logmate.entry.EntryDtos.EntryQuery;
import com.logmate.entry.EntryDtos.EntryRequest;
import com.logmate.user.User;
import com.logmate.user.UserService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * The business logic. Controllers (and later the MCP server) call these methods,
 * so the rules live in ONE place.
 *
 * @Validated + @Valid: the request is checked HERE, not only in the controller.
 * Claude's MCP tools call this service directly (they never pass through a controller),
 * so this is the one place where every caller gets the same checks.
 *
 * Every method takes a userId, which comes from CurrentUser.
 */
@Service
@Validated
public class EntryService {

    /** Per person. The free database holds 1 GB for everybody together. */
    static final int MAX_ENTRIES = 5000;

    /**
     * Letters in "extra" when it is written as JSON. It is free-form, so without this limit one entry
     * could fill the database. The links and bullet points from Claude need about 5,500 at most.
     */
    static final int MAX_EXTRA_LENGTH = 10_000;

    private final EntryRepository entries;
    private final UserService userService;
    private final JsonMapper json;

    public EntryService(EntryRepository entries, UserService userService, JsonMapper json) {
        this.entries = entries;
        this.userService = userService;
        this.json = json;
    }

    @Transactional
    public Entry create(Long userId, @Valid EntryRequest req) {
        User user = userService.getById(userId);
        // Two requests at the same moment could both pass this check and end at 5001. That is harmless,
        // so it is not worth a lock.
        if (entries.countByUserId(userId) >= MAX_ENTRIES) {
            throw new BadRequestException("You already have " + MAX_ENTRIES
                    + " entries, which is the limit. Delete some old ones first");
        }
        Entry entry = new Entry(user, req.type());
        apply(entry, req);
        return entries.save(entry);
    }

    @Transactional(readOnly = true)
    public Slice<Entry> list(Long userId, @Valid EntryQuery query) {
        return entries.findByUserId(userId, query.type(), query.status(),
                PageRequest.of(query.page(), query.size()));
    }

    /** What happened lately: like list(), but without the tasks that are still open. */
    @Transactional(readOnly = true)
    public List<Entry> recentActivity(Long userId, EntryType type, int count) {
        return entries.findActivityByUserId(userId, type, PageRequest.of(0, count));
    }

    @Transactional(readOnly = true)
    public Entry get(Long userId, Long id) {
        return entries.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Entry " + id + " not found"));
    }

    @Transactional(readOnly = true)
    public List<TypeCount> countByType(Long userId) {
        return entries.countByTypeForUserId(userId);
    }

    @Transactional(readOnly = true)
    public List<DayCount> countByDay(Long userId) {
        return entries.countByDayForUserId(userId);
    }

    @Transactional
    public Entry update(Long userId, Long id, @Valid EntryRequest req) {
        Entry entry = get(userId, id);
        entry.setType(req.type());
        apply(entry, req);
        return entry; // no save() needed: changes to a managed entity are saved at commit
    }

    /** Changes only the status of a TASK, e.g. TODO -> DONE. Used by the MCP "complete_task" tool. */
    @Transactional
    public Entry setTaskStatus(Long userId, Long id, TaskStatus status) {
        Entry entry = get(userId, id);
        if (entry.getType() != EntryType.TASK) {
            throw new BadRequestException("Entry " + id + " is a " + entry.getType() + ", only TASK entries have a status");
        }
        entry.setStatus(status);
        return entry;
    }

    @Transactional
    public void delete(Long userId, Long id) {
        entries.delete(get(userId, id));
    }

    /** Copies request fields onto the entity and enforces the rules for the status and the size of extra. */
    private void apply(Entry entry, EntryRequest req) {
        if (req.extra() != null && json.writeValueAsString(req.extra()).length() > MAX_EXTRA_LENGTH) {
            throw new BadRequestException("extra: must be at most " + MAX_EXTRA_LENGTH + " characters long as JSON");
        }
        if (req.type() == EntryType.TASK) {
            entry.setStatus(req.status() == null ? TaskStatus.TODO : req.status());
        } else if (req.status() != null) {
            throw new BadRequestException("status is only allowed for TASK entries");
        } else {
            entry.setStatus(null);
        }
        entry.setTitle(req.title().trim());
        entry.setDescription(req.description());
        entry.setLink(req.link());
        entry.setTags(req.tags() == null ? null
                : req.tags().stream().map(t -> t.trim().toLowerCase()).distinct().toList());
        entry.setEntryDate(req.entryDate());
        entry.setExtra(req.extra());
    }
}
