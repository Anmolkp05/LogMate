package com.logmate.user;

import com.logmate.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/** Profile over REST: you edit your own under /api/me, anyone reads under /api/public. */
@RestController
public class ProfileController {

    private final ProfileService profiles;
    private final CurrentUser currentUser;

    public ProfileController(ProfileService profiles, CurrentUser currentUser) {
        this.profiles = profiles;
        this.currentUser = currentUser;
    }

    @GetMapping("/api/public/{username}/profile")
    public ProfileView publicProfile(@PathVariable String username) {
        return profiles.getPublic(username);
    }

    @GetMapping("/api/me/profile")
    public ProfileView get() {
        return profiles.get(currentUser.id());
    }

    @PatchMapping("/api/me/profile")
    public ProfileView update(@Valid @RequestBody ProfileUpdate change) {
        return profiles.update(currentUser.id(), change);
    }
}
