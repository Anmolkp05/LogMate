package com.logmate.entry;

import com.logmate.common.BadRequestException;
import com.logmate.common.NotFoundException;
import com.logmate.entry.EntryDtos.EntryRequest;
import com.logmate.user.User;
import com.logmate.user.UserService;
import jakarta.validation.Valid;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * The business logic. Controllers (and later the MCP server) call these methods,
 * so the rules live in ONE place.
 *
 * @Validated + @Valid: the request is checked HERE, not only in the controller.
 * Claude's MCP tools call this service directly (they never pass through a controller),
 * so this is the one place where every caller gets the same checks.
 *
 * Private methods take a userId, which comes from CurrentUser. Only listPublic takes
 * a username, because visitors open a public page by its username.
 */
@Service
@Validated
public class EntryService {

    private final EntryRepository entries;
    private final UserService userService;

    public EntryService(EntryRepository entries, UserService userService) {
        this.entries = entries;
        this.userService = userService;
    }

    @Transactional
    public Entry create(Long userId, @Valid EntryRequest req) {
        User user = userService.getById(userId);
        Entry entry = new Entry(user, req.type());
        apply(entry, req);
        return entries.save(entry);
    }

    @Transactional(readOnly = true)
    public List<Entry> list(Long userId, EntryType type) {
        return type == null
                ? entries.findByUserIdOrderByEntryDateDescIdDesc(userId)
                : entries.findByUserIdAndTypeOrderByEntryDateDescIdDesc(userId, type);
    }

    /** Only public entries: this is what the portfolio website shows. */
    @Transactional(readOnly = true)
    public List<Entry> listPublic(String username, EntryType type) {
        Long userId = userService.getByUsername(username).getId();
        return type == null
                ? entries.findByUserIdAndIsPublicTrueOrderByEntryDateDescIdDesc(userId)
                : entries.findByUserIdAndTypeAndIsPublicTrueOrderByEntryDateDescIdDesc(userId, type);
    }

    @Transactional(readOnly = true)
    public Entry get(Long userId, Long id) {
        return entries.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new NotFoundException("Entry " + id + " not found"));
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

    /** Copies request fields onto the entity and enforces the task-status rule. */
    private void apply(Entry entry, EntryRequest req) {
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
        entry.setPublic(Boolean.TRUE.equals(req.isPublic()));
        entry.setEntryDate(req.entryDate());
        entry.setExtra(req.extra());
    }
}
