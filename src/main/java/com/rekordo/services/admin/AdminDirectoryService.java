package com.rekordo.services.admin;

import com.rekordo.configuration.StorageProperties;
import com.rekordo.entity.ActivityEventEntity;
import com.rekordo.entity.CopyEntity;
import com.rekordo.entity.FriendshipEntity;
import com.rekordo.entity.OAuthIdentityEntity;
import com.rekordo.entity.PhotoEntity;
import com.rekordo.entity.SharingSettingsEntity;
import com.rekordo.entity.UserEntity;
import com.rekordo.entity.WishlistItemEntity;
import com.rekordo.model.core.ActivityType;
import com.rekordo.model.core.FriendshipStatus;
import com.rekordo.model.core.ReleaseDto;
import com.rekordo.model.core.admin.AdminCopyDto;
import com.rekordo.model.core.admin.AdminFriendsDto;
import com.rekordo.model.core.admin.AdminOverviewDto;
import com.rekordo.model.core.admin.AdminPersonDto;
import com.rekordo.model.core.admin.AdminPhotoDto;
import com.rekordo.model.core.admin.AdminStatisticsDto;
import com.rekordo.model.core.admin.AdminUserDetailDto;
import com.rekordo.model.core.admin.AdminUserGroup;
import com.rekordo.model.core.admin.AdminUserPageDto;
import com.rekordo.model.core.admin.AdminUserRowDto;
import com.rekordo.model.core.admin.AdminUserSort;
import com.rekordo.model.core.admin.AdminWeekDto;
import com.rekordo.model.core.admin.AdminWishDto;
import com.rekordo.model.exception.AdminUserNotFoundException;
import com.rekordo.repository.ActivityEventRepository;
import com.rekordo.repository.CopyRepository;
import com.rekordo.repository.FriendshipRepository;
import com.rekordo.repository.NotificationDeviceRepository;
import com.rekordo.repository.OAuthIdentityRepository;
import com.rekordo.repository.PhotoRepository;
import com.rekordo.repository.SharingSettingsRepository;
import com.rekordo.repository.UserRepository;
import com.rekordo.repository.WishlistItemRepository;
import com.rekordo.services.metadata.CopyCatalogue;
import com.rekordo.services.storage.AvatarService;
import com.rekordo.services.storage.StorageUsageService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every account and what is in it, for the operator. Read only.
 *
 * <p>Nothing here asks {@code VisibilityService}: sharing settings are promises about other
 * collectors. What keeps this from everybody else is the admin filter chain.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminDirectoryService {

    private final AdminUserQuery userQuery;
    private final UserRepository userRepository;
    private final CopyRepository copyRepository;
    private final ActivityEventRepository activityRepository;
    private final WishlistItemRepository wishlistItemRepository;
    private final PhotoRepository photoRepository;
    private final FriendshipRepository friendshipRepository;
    private final SharingSettingsRepository sharingSettingsRepository;
    private final OAuthIdentityRepository oauthIdentityRepository;
    private final NotificationDeviceRepository deviceRepository;
    private final StorageUsageService storageUsageService;
    private final StorageProperties storageProperties;
    private final CopyCatalogue copyCatalogue;

    public AdminOverviewDto overview() {
        return userQuery.totals(storageProperties.quotaBytes());
    }

    public AdminStatisticsDto statistics() {
        AdminUserQuery.Usage usage = userQuery.usage();
        return new AdminStatisticsDto(
                Instant.now(),
                usage.users(),
                usage.usersWithCopies(),
                usage.copies(),
                usage.copiesBeforeSignup(),
                usage.earliestFirstCopySeconds(),
                userQuery.groups());
    }

    public List<AdminWeekDto> weeks() {
        return userQuery.weeks();
    }

    public AdminUserPageDto users(
            String search, List<AdminUserGroup> groups, AdminUserSort sort, boolean descending, int page, int size) {
        List<AdminUserQuery.Counts> counts = userQuery.page(search, groups, sort, descending, page, size);
        Map<UUID, UserEntity> people = byId(counts.stream().map(AdminUserQuery.Counts::id).toList());
        List<AdminUserRowDto> rows = counts.stream()
                .filter(count -> people.containsKey(count.id()))
                .map(count -> row(people.get(count.id()), count))
                .toList();
        return new AdminUserPageDto(rows, userQuery.count(search, groups), page, size);
    }

    public AdminUserDetailDto user(UUID userId) {
        UserEntity user = require(userId);
        SharingSettingsEntity sharing = sharingSettingsRepository
                .findById(userId)
                .orElseGet(() -> SharingSettingsEntity.defaultsFor(userId));
        return new AdminUserDetailDto(
                row(user, userQuery.one(userId)),
                user.getPasswordHash() != null,
                oauthIdentityRepository.findAllByUserId(userId).stream()
                        .map(OAuthIdentityEntity::getProvider)
                        .distinct()
                        .sorted()
                        .toList(),
                storageUsageService.usage(userId),
                new AdminUserDetailDto.Sharing(
                        sharing.getCollectionVisibility(),
                        sharing.getWishlistVisibility(),
                        sharing.isFindable(),
                        sharing.isPricesPublic(),
                        sharing.isRatingsShared()),
                deviceRepository.findAllByUserIdOrderByCreatedAtAsc(userId).size());
    }

    public List<AdminCopyDto> copies(UUID userId) {
        require(userId);
        List<CopyEntity> copies = copyRepository.findAllByUserIdAndDeletedAtIsNullOrderByCreatedAtDesc(userId);
        Map<String, ReleaseDto> releases = copyCatalogue.forCopies(copies);
        Map<UUID, UUID> previews = previews(userId, copies);
        Map<UUID, Instant> uploads = uploads(userId);
        return copies.stream()
                .map(copy -> copy(copy, releases.get(CopyCatalogue.keyOf(copy)), previews.get(copy.getId()), uploads.get(copy.getId())))
                .toList();
    }

    public List<AdminWishDto> wishlist(UUID userId) {
        require(userId);
        List<WishlistItemEntity> wishes =
                wishlistItemRepository.findAllByUserIdAndDeletedAtIsNullOrderByCreatedAtDesc(userId);
        Map<String, ReleaseDto> known = copyCatalogue.lookup(
                wishes.stream().map(WishlistItemEntity::getReleaseId).toList(),
                wishes.stream().map(WishlistItemEntity::getAlbumId).toList());
        return wishes.stream()
                .map(wish -> new AdminWishDto(
                        wish.getId(),
                        wish.getAlbumId(),
                        wish.getReleaseId(),
                        wish.getTitle(),
                        wish.getArtistName(),
                        wish.getYear(),
                        wish.getDesiredFormat(),
                        wish.getNote(),
                        // The sleeve they picked, or else the album's.
                        first(cover(known.get(wish.getReleaseId())), cover(known.get(wish.getAlbumId()))),
                        wish.getPendingBarcode(),
                        wish.getCreatedAt()))
                .toList();
    }

    public AdminFriendsDto friends(UUID userId) {
        require(userId);
        List<FriendshipEntity> accepted =
                friendshipRepository.findAllByUserAndStatus(userId, FriendshipStatus.ACCEPTED);
        List<FriendshipEntity> pending = friendshipRepository.findAllByUserAndStatus(userId, FriendshipStatus.PENDING);
        Map<UUID, UserEntity> people = byId(java.util.stream.Stream.concat(accepted.stream(), pending.stream())
                .map(friendship -> friendship.otherThan(userId))
                .distinct()
                .toList());
        return new AdminFriendsDto(
                entries(accepted, userId, people),
                entries(pending.stream().filter(f -> f.getAddresseeId().equals(userId)).toList(), userId, people),
                entries(pending.stream().filter(f -> f.getRequesterId().equals(userId)).toList(), userId, people));
    }

    public List<AdminPhotoDto> photos(UUID userId) {
        require(userId);
        List<PhotoEntity> photos = photoRepository
                .findAllByUserIdAndDeletedAtIsNullAndStorageKeyIsNotNullOrderByCreatedAtDesc(userId);
        List<CopyEntity> copies = copyRepository.findAllByUserIdAndIdIn(
                userId, photos.stream().map(PhotoEntity::getCopyId).filter(Objects::nonNull).distinct().toList());
        Map<String, ReleaseDto> releases = copyCatalogue.forCopies(copies);
        Map<UUID, AdminCopyDto> pictured = copies.stream()
                .map(copy -> copy(copy, releases.get(CopyCatalogue.keyOf(copy)), null, null))
                .collect(Collectors.toMap(AdminCopyDto::id, Function.identity()));
        Map<UUID, WishlistItemEntity> wishes = wishlistItemRepository
                .findAllByUserIdAndIdIn(
                        userId,
                        photos.stream().map(PhotoEntity::getWishId).filter(Objects::nonNull).distinct().toList())
                .stream()
                .collect(Collectors.toMap(WishlistItemEntity::getId, Function.identity()));
        return photos.stream()
                .map(photo -> {
                    // HashMap answers null for a null key, which is what the unset owner is.
                    AdminCopyDto copy = pictured.get(photo.getCopyId());
                    WishlistItemEntity wish = wishes.get(photo.getWishId());
                    return new AdminPhotoDto(
                            photo.getId(),
                            photo.getContentType(),
                            photo.getByteSize(),
                            photo.getCreatedAt(),
                            photo.getCopyId(),
                            photo.getWishId(),
                            copy != null ? copy.title() : wish != null ? wish.getTitle() : null,
                            copy != null ? copy.artistName() : wish != null ? wish.getArtistName() : null);
                })
                .toList();
    }

    private static AdminCopyDto copy(CopyEntity copy, ReleaseDto release, UUID previewPhotoId, Instant uploadedAt) {
        return new AdminCopyDto(
                copy.getId(),
                copy.getReleaseId(),
                copy.getAlbumId(),
                first(copy.getManualTitle(), release == null ? null : release.title()),
                first(copy.getManualArtist(), release == null ? null : release.artistName()),
                copy.getManualYear() != null ? copy.getManualYear() : release == null ? null : release.year(),
                CopyCatalogue.formatOf(copy, release),
                first(copy.getManualLabel(), release == null ? null : release.label()),
                first(copy.getManualCatalogNumber(), release == null ? null : release.catalogNumber()),
                cover(release),
                previewPhotoId,
                copy.getCondition(),
                copy.getSleeveCondition(),
                copy.getRating(),
                copy.getPricePaidCents(),
                copy.getCurrency(),
                copy.getPurchasedOn(),
                copy.getPurchasedAt(),
                copy.getNotes(),
                copy.getPendingBarcode(),
                copy.isHidden(),
                copy.getPendingBarcode() == null && isLocal(CopyCatalogue.keyOf(copy)),
                copy.getCreatedAt(),
                uploadedAt);
    }

    /**
     * When each copy reached the server, which no copy says itself: its own date is the
     * device's. Known from the activity it caused, so not for imported ones.
     */
    private Map<UUID, Instant> uploads(UUID userId) {
        return activityRepository
                .findAllByActorIdAndTypeIn(userId, List.of(ActivityType.COPY_ADDED, ActivityType.WISH_FULFILLED))
                .stream()
                .filter(event -> event.getSubjectId() != null)
                .collect(Collectors.toMap(
                        ActivityEventEntity::getSubjectId,
                        ActivityEventEntity::getRecordedAt,
                        (one, other) -> one.isBefore(other) ? one : other));
    }

    /** The first photo of each copy, in the order its owner's strip draws them. */
    private Map<UUID, UUID> previews(UUID userId, List<CopyEntity> copies) {
        Map<UUID, UUID> first = new HashMap<>();
        if (!copies.isEmpty()) {
            List<UUID> ids = copies.stream().map(CopyEntity::getId).toList();
            for (PhotoEntity photo : photoRepository.findVisibleForCopies(userId, ids)) {
                first.putIfAbsent(photo.getCopyId(), photo.getId());
            }
        }
        return first;
    }

    private static List<AdminFriendsDto.Entry> entries(
            List<FriendshipEntity> friendships, UUID userId, Map<UUID, UserEntity> people) {
        return friendships.stream()
                .filter(friendship -> people.containsKey(friendship.otherThan(userId)))
                .map(friendship -> {
                    Instant answered = friendship.getRespondedAt();
                    return new AdminFriendsDto.Entry(
                            person(people.get(friendship.otherThan(userId))),
                            answered != null ? answered : friendship.getCreatedAt());
                })
                .toList();
    }

    private UserEntity require(UUID userId) {
        return userRepository.findById(userId).orElseThrow(() -> new AdminUserNotFoundException(userId));
    }

    private Map<UUID, UserEntity> byId(Collection<UUID> ids) {
        return userRepository.findAllByIdIn(ids).stream()
                .collect(Collectors.toMap(UserEntity::getId, Function.identity()));
    }

    private static AdminUserRowDto row(UserEntity user, AdminUserQuery.Counts counts) {
        return new AdminUserRowDto(
                person(user),
                user.getEmailVerifiedAt() != null,
                user.getCreatedAt(),
                user.getSignupMethod(),
                user.getSignupPlatform(),
                counts.copies(),
                counts.copiesBeforeSignup(),
                counts.firstCopyAt(),
                counts.wishes(),
                counts.friends(),
                counts.photos(),
                counts.storageBytes(),
                counts.lastAddedAt());
    }

    private static AdminPersonDto person(UserEntity user) {
        return new AdminPersonDto(
                user.getId(), user.getHandle(), user.getDisplayName(), user.getEmail(), AvatarService.urlFor(user));
    }

    private static boolean isLocal(String id) {
        return id != null && id.startsWith("local:");
    }

    private static String cover(ReleaseDto release) {
        return release == null ? null : release.coverArtUrl();
    }

    private static String first(String preferred, String otherwise) {
        return preferred != null && !preferred.isBlank() ? preferred : otherwise;
    }
}
