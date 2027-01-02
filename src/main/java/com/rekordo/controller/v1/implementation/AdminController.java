package com.rekordo.controller.v1.implementation;

import com.rekordo.controller.v1.schema.AdminApi;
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
import com.rekordo.services.admin.AdminDirectoryService;
import com.rekordo.services.storage.PhotoService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class AdminController implements AdminApi {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    private final AdminDirectoryService directory;
    private final PhotoService photoService;

    @Override
    public ResponseEntity<AdminSessionDto> adminSession(AdminAuthenticationToken admin) {
        return ResponseEntity.ok(
                new AdminSessionDto(admin.getPrincipal().name(), admin.getPrincipal().expiresAt()));
    }

    @Override
    public ResponseEntity<AdminOverviewDto> adminOverview() {
        return ResponseEntity.ok(directory.overview());
    }

    @Override
    public ResponseEntity<AdminStatisticsDto> adminStatistics() {
        return ResponseEntity.ok(directory.statistics());
    }

    @Override
    public ResponseEntity<List<AdminWeekDto>> adminStatisticsWeeks() {
        return ResponseEntity.ok(directory.weeks());
    }

    @Override
    public ResponseEntity<AdminUserPageDto> adminUsers(
            String query, List<AdminUserGroup> groups, AdminUserSort sort, boolean descending, int page, int size) {
        return ResponseEntity.ok(directory.users(query, groups, sort, descending, page, size));
    }

    @Override
    public ResponseEntity<AdminUserDetailDto> adminUser(UUID id, AdminAuthenticationToken admin) {
        // Looking into somebody's account leaves a trace, even when it is the operator.
        log.info("Admin {} opened account {}", admin.getPrincipal().name(), id);
        return ResponseEntity.ok(directory.user(id));
    }

    @Override
    public ResponseEntity<List<AdminCopyDto>> adminUserCopies(UUID id) {
        return ResponseEntity.ok(directory.copies(id));
    }

    @Override
    public ResponseEntity<List<AdminWishDto>> adminUserWishlist(UUID id) {
        return ResponseEntity.ok(directory.wishlist(id));
    }

    @Override
    public ResponseEntity<AdminFriendsDto> adminUserFriends(UUID id) {
        return ResponseEntity.ok(directory.friends(id));
    }

    @Override
    public ResponseEntity<List<AdminPhotoDto>> adminUserPhotos(UUID id) {
        return ResponseEntity.ok(directory.photos(id));
    }

    @Override
    public ResponseEntity<Resource> adminPhotoContent(UUID id, AdminAuthenticationToken admin) {
        log.info("Admin {} opened photo {}", admin.getPrincipal().name(), id);
        PhotoService.Download download = photoService.downloadForOperator(id);
        // No cache header of its own: Spring Security's no-store is right here, because the
        // browser should not keep other people's pictures after the session has ended.
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .contentLength(download.byteSize())
                .body(new InputStreamResource(download.stream()));
    }
}
