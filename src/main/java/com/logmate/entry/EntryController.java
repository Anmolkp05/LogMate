package com.logmate.entry;

import com.logmate.entry.EntryDtos.EntryPage;
import com.logmate.entry.EntryDtos.EntryQuery;
import com.logmate.entry.EntryDtos.EntryRequest;
import com.logmate.entry.EntryDtos.EntryResponse;
import com.logmate.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * Private API: "me" is whoever CurrentUser says it is.
 * The URL has no username, so nobody can ask for someone else's entries by typing their name.
 */
@RestController
@RequestMapping("/api/me/entries")
public class EntryController {

    private final EntryService service;
    private final CurrentUser currentUser;

    public EntryController(EntryService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EntryResponse create(@Valid @RequestBody EntryRequest req) {
        return EntryResponse.from(service.create(currentUser.id(), req));
    }

    @GetMapping
    public EntryPage list(@RequestParam(required = false) EntryType type,
                          @RequestParam(required = false) TaskStatus status,
                          @RequestParam(required = false) Integer page,
                          @RequestParam(required = false) Integer size) {
        return EntryPage.from(service.list(currentUser.id(), new EntryQuery(type, status, page, size)));
    }

    @GetMapping("/{id}")
    public EntryResponse get(@PathVariable Long id) {
        return EntryResponse.from(service.get(currentUser.id(), id));
    }

    @PutMapping("/{id}")
    public EntryResponse update(@PathVariable Long id, @Valid @RequestBody EntryRequest req) {
        return EntryResponse.from(service.update(currentUser.id(), id, req));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(currentUser.id(), id);
    }
}
