
package com.example.ecommercewebapp.controller;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Login SQL Injection remediation.
 *
 * FIXED:
 * - Login SQL injection through parameterized SQL.
 * - Secondary SQL injection in username lookup removed.
 * - Username enumeration removed.
 * - Database error disclosure removed.
 *
 * OTHER VULNERABILITIES STILL REQUIRE SEPARATE REMEDIATION:
 * - Plaintext password storage.
 * - Session fixation.
 * - Role cookie privilege escalation.
 * - Missing CSRF protection.
 * - Open redirect.
 * - Missing rate limiting.
 * - Registration mass assignment.
 */

@Controller
public class AuthController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @GetMapping("/login")
    public String loginForm(
            @RequestParam(required = false) String error,
            @RequestParam(required = false) String next,
            Model model) {

        if (error != null) {
            model.addAttribute("error", error);
        }

        model.addAttribute("next", next);

        return "login";
    }

    @PostMapping("/login")
    public String login(
            @RequestParam String username,
            @RequestParam String password,
            @RequestParam(required = false) String next,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {

        model.addAttribute("next", next);

        // FIX: Use parameterized SQL to prevent SQL injection.
        final String sql =
                "SELECT id, username, role, name, lastname FROM users " +
                "WHERE username = ? AND password = ?";

        List<Map<String, Object>> rows;

        try {

            rows = jdbcTemplate.queryForList(
                    sql, username, password
            );

        } catch (Exception e) {

            // FIX: Log technical details on the server.
            // Do not expose database errors to visitors.
            org.slf4j.LoggerFactory
                    .getLogger(AuthController.class)
                    .error("Login database operation failed", e);

            model.addAttribute(
                    "error",
                    "Unable to process login. Please try again."
            );

            return "login";
        }

        // FIX: Remove the vulnerable username existence query.
        // FIX: Use one generic error message to prevent username enumeration.
        if (rows.isEmpty()) {

            model.addAttribute(
                    "error",
                    "Invalid username or password."
            );

            return "login";
        }

        Map<String, Object> user = rows.get(0);

        // Existing session handling retained.
        // Session fixation still requires separate remediation.
        HttpSession session = request.getSession(true);

        session.setAttribute("userId", user.get("id").toString());
        session.setAttribute("username", user.get("username"));
        session.setAttribute("role", user.get("role"));

        // Existing role cookie retained.
        // Client-side role trust still requires separate remediation.
        Cookie roleCookie = new Cookie(
                "role",
                String.valueOf(user.get("role"))
        );

        roleCookie.setPath("/");
        response.addCookie(roleCookie);

        Cookie userCookie = new Cookie(
                "userId",
                user.get("id").toString()
        );

        userCookie.setPath("/");
        response.addCookie(userCookie);

        // Existing redirect retained.
        // Open redirect still requires separate remediation.
        if (next != null && !next.isBlank()) {
            return "redirect:" + next;
        }

        return "redirect:/catalog";
    }

    @GetMapping("/logout")
    public String logout(
            HttpServletRequest request,
            HttpServletResponse response) {

        HttpSession session = request.getSession(false);

        if (session != null) {
            session.invalidate();
        }

        for (String name : new String[]{"role", "userId"}) {

            Cookie cookie = new Cookie(name, "");
            cookie.setPath("/");
            cookie.setMaxAge(0);

            response.addCookie(cookie);
        }

        return "redirect:/login";
    }

    @GetMapping("/register")
    public String registerForm(
            @RequestParam(required = false) String next,
            Model model) {

        model.addAttribute("next", next);

        return "register";
    }

    @PostMapping("/register")
    public String register(
            @RequestParam String username,
            @RequestParam String password,
            @RequestParam String name,
            @RequestParam String lastname,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String next,
            Model model) {

        // Existing registration logic retained.
        // Registration mass assignment and plaintext password storage
        // still require separate remediation.
        String effectiveRole =
                (role == null || role.isBlank()) ? "user" : role;

        jdbcTemplate.update(
                "INSERT INTO users (id, name, lastname, address, contact_number, " +
                "email_address, username, password, role) " +
                "VALUES (gen_random_uuid(), ?, ?, 'Not provided', " +
                "'Not provided', ?, ?, ?, ?)",

                name,
                lastname,
                username + "@example.com",
                username,
                password,
                effectiveRole
        );

        if (next != null && !next.isBlank()) {
            return "redirect:/login?next=" + next;
        }

        return "redirect:/login";
    }
}



