package com.rekordo.controller.v1.schema;

import com.rekordo.services.admin.AdminCookieFactory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Signing in to the admin panel. The first two are page navigations, never fetched. */
@RequestMapping("/api/v1/admin/auth")
@Tag(name = "Admin auth")
public interface AdminAuthApi {

    @GetMapping("/login")
    @Operation(summary = "Send the browser to Authentik")
    @ApiResponse(responseCode = "302", description = "To Authentik, or back to /admin?error=unavailable")
    ResponseEntity<Void> adminLogin(
            @Parameter(description = "Ask for a sign-in even if Authentik still has one")
                    @RequestParam(value = "switchAccount", defaultValue = "false")
                    boolean switchAccount);

    @GetMapping("/callback")
    @Operation(
            summary = "Where Authentik sends the browser back to",
            description = "Ends at /admin. When it did not work, with ?error=noAccess and the account's name,"
                    + " or ?error=failed and a reason.")
    @ApiResponse(responseCode = "302", description = "To the admin panel")
    ResponseEntity<Void> adminCallback(
            @RequestParam(value = "code", required = false) String code,
            @RequestParam(value = "state", required = false) String state,
            @RequestParam(value = "error", required = false) String error,
            @Parameter(hidden = true) @CookieValue(name = AdminCookieFactory.STATE_COOKIE, required = false)
                    String binding);

    @PostMapping("/logout")
    @Operation(summary = "End the admin session in this browser")
    @ApiResponse(responseCode = "204", description = "Signed out")
    ResponseEntity<Void> adminLogout();
}
