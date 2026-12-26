package com.logmate.web;

import com.logmate.security.CurrentUser;
import com.logmate.user.UserService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/** The personal page behind the login. For now it only greets the person. */
@Controller
public class DashboardController {

    private final UserService users;
    private final CurrentUser currentUser;

    public DashboardController(UserService users, CurrentUser currentUser) {
        this.users = users;
        this.currentUser = currentUser;
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        model.addAttribute("name", users.getById(currentUser.id()).getName());
        return "dashboard";
    }
}
