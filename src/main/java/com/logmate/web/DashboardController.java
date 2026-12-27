package com.logmate.web;

import com.logmate.common.BadRequestException;
import com.logmate.common.NotFoundException;
import com.logmate.entry.Entry;
import com.logmate.entry.EntryDtos.EntryQuery;
import com.logmate.entry.EntryService;
import com.logmate.entry.EntryType;
import com.logmate.entry.TaskStatus;
import com.logmate.entry.TypeCount;
import com.logmate.oauth.ClaudeConnections;
import com.logmate.security.CurrentUser;
import com.logmate.user.Profile;
import com.logmate.user.ProfileService;
import com.logmate.user.ProfileView;
import jakarta.validation.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The personal pages behind the login. Everything shown or changed belongs to CurrentUser.
 *
 * It has no rules of its own: it calls the same services as the REST API and Claude's tools.
 */
@Controller
public class DashboardController {

    private static final int TASKS_ON_OVERVIEW = 5;
    private static final int LATEST_ON_OVERVIEW = 3;

    private final EntryService entries;
    private final ProfileService profiles;
    private final CurrentUser currentUser;
    private final ClaudeConnections connections;
    private final String mcpUrl;

    public DashboardController(EntryService entries, ProfileService profiles, CurrentUser currentUser,
                               ClaudeConnections connections, @Value("${logmate.url}") String url) {
        this.entries = entries;
        this.profiles = profiles;
        this.currentUser = currentUser;
        this.connections = connections;
        this.mcpUrl = url + "/mcp";
    }

    /** Every page has the same tabs at the top. */
    @ModelAttribute("tabs")
    Tab[] tabs() {
        return Tab.values();
    }

    /** The overview: open tasks first, then the newest few of every other type. */
    @GetMapping("/dashboard")
    public String overview(Model model) {
        Long me = currentUser.id();
        ProfileView person = profiles.get(me);
        model.addAttribute("name", person.name());
        model.addAttribute("headline", person.headline());
        model.addAttribute("profile", person.profile());
        model.addAttribute("hasDetails", !person.profile().equals(Profile.empty()));

        // What is already started comes before what is still to do.
        model.addAttribute("openTasks", Stream.of(TaskStatus.IN_PROGRESS, TaskStatus.TODO)
                .flatMap(status -> newest(me, EntryType.TASK, status, TASKS_ON_OVERVIEW).stream())
                .limit(TASKS_ON_OVERVIEW).toList());
        Map<Tab, List<EntryCard>> latest = new EnumMap<>(Tab.class);
        for (Tab tab : Tab.values()) {
            if (tab != Tab.TASKS) {
                latest.put(tab, newest(me, tab.getType(), null, LATEST_ON_OVERVIEW));
            }
        }
        model.addAttribute("latest", latest);

        LocalDate today = LocalDate.now();
        model.addAttribute("activity", ActivityCalendar.of(entries.countByDay(me,
                ActivityCalendar.firstDay(today), ActivityCalendar.lastDay(today)), today));
        addCounts(me, model);

        model.addAttribute("connected", connections.isConnected(me));
        model.addAttribute("mcpUrl", mcpUrl);
        return "dashboard";
    }

    /** One tab: all entries of one type, in pages. Spring picks this method when the address has a type. */
    @GetMapping(path = "/dashboard", params = "type")
    public String tab(@RequestParam EntryType type,
                      @RequestParam(required = false) TaskStatus status,
                      @RequestParam(required = false) Integer page, Model model) {
        Long me = currentUser.id();
        Slice<Entry> slice = entries.list(me, new EntryQuery(type, status, page, null));
        model.addAttribute("tab", Tab.of(type));
        model.addAttribute("status", status);
        model.addAttribute("page", slice.getNumber());
        model.addAttribute("hasMore", slice.hasNext());
        model.addAttribute("entries", slice.stream().map(EntryCard::from).toList());
        addCounts(me, model);
        return "entries";
    }

    /**
     * The "Mark done" button. type, status and page only say where the button was, to go back there.
     * They are enums and a number, not an address, so nobody can use them to send people to another site.
     */
    @PostMapping("/dashboard/tasks/{id}/done")
    public String markDone(@PathVariable Long id,
                           @RequestParam(required = false) EntryType type,
                           @RequestParam(required = false) TaskStatus status,
                           @RequestParam(required = false) Integer page, RedirectAttributes next) {
        Long me = currentUser.id();
        TaskStatus before = entries.get(me, id).getStatus();
        Entry task = entries.setTaskStatus(me, id, TaskStatus.DONE);
        if (before != TaskStatus.DONE) {
            // Flash attributes live for exactly one more page: the one that says "Done" and offers Undo.
            next.addFlashAttribute("doneId", id);
            next.addFlashAttribute("doneTitle", task.getTitle());
            next.addFlashAttribute("doneBefore", before.name());
        }
        return backTo(type, status, page);
    }

    /** Undo, and the tick of a finished task. "to" is the status from before, so a started task stays started. */
    @PostMapping("/dashboard/tasks/{id}/reopen")
    public String reopen(@PathVariable Long id,
                         @RequestParam(defaultValue = "TODO") TaskStatus to,
                         @RequestParam(required = false) EntryType type,
                         @RequestParam(required = false) TaskStatus status,
                         @RequestParam(required = false) Integer page) {
        if (to == TaskStatus.DONE) {
            throw new BadRequestException("A reopened task can't be DONE");
        }
        entries.setTaskStatus(currentUser.id(), id, to);
        return backTo(type, status, page);
    }

    private static String backTo(EntryType type, TaskStatus status, Integer page) {
        return "redirect:" + UriComponentsBuilder.fromPath("/dashboard")
                .queryParamIfPresent("type", Optional.ofNullable(type))
                .queryParamIfPresent("status", Optional.ofNullable(status))
                .queryParamIfPresent("page", Optional.ofNullable(page))
                .toUriString();
    }

    @PostMapping("/dashboard/disconnect")
    public String disconnectClaude() {
        connections.disconnect(currentUser.id());
        return "redirect:/dashboard";
    }

    /** E.g. Claude deleted the task while this page was still open. Someone else's task looks the same. */
    @ExceptionHandler(NotFoundException.class)
    ModelAndView notFound() {
        return problem(HttpStatus.NOT_FOUND, "This entry does not exist any more.");
    }

    /** Without this, GlobalExceptionHandler would answer a person with JSON. */
    @ExceptionHandler({BadRequestException.class, ConstraintViolationException.class,
            MethodArgumentTypeMismatchException.class})
    ModelAndView badRequest() {
        return problem(HttpStatus.BAD_REQUEST, "This address or button does not work.");
    }

    private static ModelAndView problem(HttpStatus status, String message) {
        return new ModelAndView("problem", Map.of("message", message), status);
    }

    /** The numbers in the menu. For tasks only the open ones count, because those still need work. */
    private void addCounts(Long userId, Model model) {
        Map<String, Long> counts = new HashMap<>();
        for (TypeCount each : entries.countByType(userId)) {
            if (each.status() != TaskStatus.DONE) {
                counts.merge(Tab.of(each.type()).name(), each.count(), Long::sum);
            }
        }
        model.addAttribute("counts", counts);
    }

    private List<EntryCard> newest(Long userId, EntryType type, TaskStatus status, int count) {
        return entries.list(userId, new EntryQuery(type, status, 0, count)).stream().map(EntryCard::from).toList();
    }
}
