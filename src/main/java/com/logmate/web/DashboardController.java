package com.logmate.web;

import com.logmate.oauth.ClaudeConnections;
import com.logmate.security.CurrentUser;
import com.logmate.user.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

/** The personal page behind the login. For now it greets the person and connects or disconnects Claude. */
@Controller
public class DashboardController {

    private final UserService users;
    private final CurrentUser currentUser;
    private final ClaudeConnections connections;
    private final String mcpUrl;

    public DashboardController(UserService users, CurrentUser currentUser, ClaudeConnections connections,
                               @Value("${logmate.url}") String url) {
        this.users = users;
        this.currentUser = currentUser;
        this.connections = connections;
        this.mcpUrl = url + "/mcp";
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        model.addAttribute("name", users.getById(currentUser.id()).getName());
        model.addAttribute("connected", connections.isConnected(currentUser.id()));
        model.addAttribute("mcpUrl", mcpUrl);
        return "dashboard";
    }

    @PostMapping("/dashboard/disconnect")
    public String disconnectClaude() {
        connections.disconnect(currentUser.id());
        return "redirect:/dashboard";
    }
}
