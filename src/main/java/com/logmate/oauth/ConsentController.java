package com.logmate.oauth;

import com.logmate.security.CurrentUser;
import com.logmate.security.SecurityHeadersFilter;
import com.logmate.user.UserService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.net.URI;

/** The "Allow Claude?" page. Its form goes back to /oauth2/authorize, where Spring handles the answer. */
@Controller
class ConsentController {

    static final String PATH = "/connect-claude";

    private final ClaudeConnections connections;
    private final UserService users;
    private final CurrentUser currentUser;

    ConsentController(ClaudeConnections connections, UserService users, CurrentUser currentUser) {
        this.connections = connections;
        this.users = users;
        this.currentUser = currentUser;
    }

    /**
     * "state" is the secret number of this one sign-in. Everything shown comes from the request that
     * was already checked and saved under it, never from the address bar, which anybody can edit.
     */
    @GetMapping(PATH)
    String ask(@RequestParam(defaultValue = "") String state, Model model, HttpServletResponse response) {
        OAuth2Authorization signIn = state.isEmpty() ? null
                : connections.findByToken(state, new OAuth2TokenType(OAuth2ParameterNames.STATE));
        if (signIn == null || !signIn.getPrincipalName().equals(String.valueOf(currentUser.id()))) {
            return "redirect:/dashboard";   // already answered, or someone else's
        }
        OAuth2AuthorizationRequest request = signIn.getAttribute(OAuth2AuthorizationRequest.class.getName());
        URI backTo = URI.create(request.getRedirectUri());

        model.addAttribute("name", users.getById(currentUser.id()).getName());
        model.addAttribute("state", state);
        model.addAttribute("clientId", request.getClientId());
        model.addAttribute("scope", ClaudeClients.SCOPE);
        model.addAttribute("backTo", backTo.getAuthority());
        model.addAttribute("onThisComputer", "http".equals(backTo.getScheme()));

        response.setHeader("Content-Security-Policy", SecurityHeadersFilter.CSP_WITH_FORMS_THAT_LEAVE);
        return "connect-claude";
    }
}
