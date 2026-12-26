package com.logmate.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.Principal;

/** The start page, where people log in. */
@Controller
public class LoginController {

    /** Spring passes a null principal when nobody is logged in. */
    @GetMapping("/")
    public String login(Principal principal, @RequestParam(required = false) String error, Model model) {
        if (principal != null) {
            return "redirect:/dashboard";
        }
        model.addAttribute("loginFailed", error != null);
        return "login";
    }
}
