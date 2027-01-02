package com.rekordo.controller.v1.schema;

import com.rekordo.model.core.admin.AdminCopyDto;
import com.rekordo.model.core.admin.AdminFriendsDto;
import com.rekordo.model.core.admin.AdminOverviewDto;
import com.rekordo.model.core.admin.AdminPhotoDto;
import com.rekordo.model.core.admin.AdminSessionDto;
import com.rekordo.model.core.admin.AdminStatisticsDto;
import com.rekordo.model.core.admin.AdminUserDetailDto;
import com.rekordo.model.core.admin.AdminUserGroup;
import com.rekordo.model.core.admin.AdminUserPageDto;
import com.rekordo.model.core.admin.AdminUserSort;
import com.rekordo.model.core.admin.AdminWeekDto;
import com.rekordo.model.core.admin.AdminWishDto;
import com.rekordo.security.AdminAuthenticationToken;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.UUID;

/**
 * The operator's view of every account. Read only, and past all sharing settings.
 *
 * <p>Everything answers 401 without an admin session; an ordinary access token is not one.
 */
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin")
public interface AdminApi {

    @GetMapping("/session")
    @Operation(summary = "Who is signed in to the admin panel")
    @ApiResponse(responseCode = "200", description = "The session")
    @ApiResponse(responseCode = "401", description = "No admin session")
    ResponseEntity<AdminSessionDto> adminSession(@Parameter(hidden = true) AdminAuthenticationToken admin);

    @GetMapping("/overview")
    @Operation(summary = "Totals over all accounts")
    ResponseEntity<AdminOverviewDto> adminOverview();

    @GetMapping("/statistics")
    @Operation(summary = "How the app is used, over all accounts")
    ResponseEntity<AdminStatisticsDto> adminStatistics();

    @GetMapping("/statistics/weeks")
    @Operation(summary = "New accounts and added copies by week, from the first to the current one")
    ResponseEntity<List<AdminWeekDto>> adminStatisticsWeeks();

    @GetMapping("/users")
    @Operation(summary = "All accounts, searched by name, handle or e-mail, in all of the given groups")
    ResponseEntity<AdminUserPageDto> adminUsers(
            @RequestParam(value = "q", defaultValue = "") String query,
            @RequestParam(value = "group", defaultValue = "") List<AdminUserGroup> groups,
            @RequestParam(value = "sort", defaultValue = "JOINED") AdminUserSort sort,
            @RequestParam(value = "descending", defaultValue = "true") boolean descending,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", defaultValue = "50") @Min(1) @Max(200) int size);

    @GetMapping("/users/{id}")
    @Operation(summary = "One account")
    @ApiResponse(responseCode = "200", description = "The account")
    @ApiResponse(responseCode = "404", description = "No such account")
    ResponseEntity<AdminUserDetailDto> adminUser(
            @PathVariable UUID id, @Parameter(hidden = true) AdminAuthenticationToken admin);

    @GetMapping("/users/{id}/copies")
    @Operation(summary = "The whole collection, hidden copies included, newest first")
    ResponseEntity<List<AdminCopyDto>> adminUserCopies(@PathVariable UUID id);

    @GetMapping("/users/{id}/wishlist")
    @Operation(summary = "The whole wishlist, newest first")
    ResponseEntity<List<AdminWishDto>> adminUserWishlist(@PathVariable UUID id);

    @GetMapping("/users/{id}/friends")
    @Operation(summary = "Friends and open requests")
    ResponseEntity<AdminFriendsDto> adminUserFriends(@PathVariable UUID id);

    @GetMapping("/users/{id}/photos")
    @Operation(summary = "Uploaded photos, newest first")
    ResponseEntity<List<AdminPhotoDto>> adminUserPhotos(@PathVariable UUID id);

    @GetMapping("/photos/{id}/content")
    @Operation(summary = "A photo's bytes, whatever its owner shares")
    @ApiResponse(responseCode = "200", description = "The image")
    @ApiResponse(responseCode = "404", description = "No such photo")
    ResponseEntity<Resource> adminPhotoContent(
            @PathVariable UUID id, @Parameter(hidden = true) AdminAuthenticationToken admin);
}
