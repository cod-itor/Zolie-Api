package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Ages;
import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.AdminUserActionRequest;
import com.example.zolieapi.dto.request.ModerationActionRequest;
import com.example.zolieapi.dto.response.AdminActionResponse;
import com.example.zolieapi.dto.response.AdminReportResponse;
import com.example.zolieapi.dto.response.AdminStatsResponse;
import com.example.zolieapi.dto.response.AdminUserResponse;
import com.example.zolieapi.dto.response.AdminUserRowResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.ReportMapper;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.ModerationAction;
import com.example.zolieapi.model.Report;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.AccountStatus;
import com.example.zolieapi.model.enums.ModerationActionType;
import com.example.zolieapi.model.enums.NotificationTarget;
import com.example.zolieapi.model.enums.NotificationType;
import com.example.zolieapi.model.enums.ReportStatus;
import com.example.zolieapi.model.enums.ReportTarget;
import com.example.zolieapi.model.enums.UserRole;
import com.example.zolieapi.repository.AdminStatsRepository;
import com.example.zolieapi.repository.DeviceTokenRepository;
import com.example.zolieapi.repository.ModerationActionRepository;
import com.example.zolieapi.repository.ReportRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.AccountService;
import com.example.zolieapi.service.AdminService;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.NotificationService;
import com.example.zolieapi.service.ReportTargetService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminServiceImpl implements AdminService {

    private static final int MAX_NOTE = 500;
    private static final int MAX_QUERY = 100;
    private static final String ANY = "any";
    private static final Set<String> USER_STATUSES = Set.of("active", "suspended", "deactivated", "deleting");
    private static final ZoneId CAMBODIA = ZoneId.of("Asia/Phnom_Penh");

    private final ReportRepository reportRepository;
    private final ModerationActionRepository actionRepository;
    private final UserRepository userRepository;
    private final ReportTargetService reportTargetService;
    private final NotificationService notificationService;
    private final ReportMapper reportMapper;
    private final UserMapper userMapper;
    private final AdminStatsRepository statsRepository;
    private final DeviceTokenRepository deviceTokenRepository;
    private final AccountService accountService;
    private final MediaService mediaService;

    @Override
    @Transactional(readOnly = true)
    public CursorPage<AdminReportResponse> listReports(String status, String cursor, Integer limit) {
        ReportStatus parsed = status == null ? ReportStatus.OPEN : Enums.parse(ReportStatus.class, status, "status");
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decodeAscending(cursor);
        return CursorPage.of(reportRepository.findQueue(Enums.value(parsed), from.time(), from.id(), size + 1), size,
                report -> new Cursor(report.getCreatedAt(), report.getId()), this::toResponses);
    }

    @Override
    @Transactional
    public AdminReportResponse act(UUID adminId, UUID reportId, ModerationActionRequest request) {
        Report report = reportRepository.findById(reportId).orElseThrow(ApiException::notFound);
        boolean reviewed = report.getStatus() == ReportStatus.RESOLVED || report.getStatus() == ReportStatus.DISMISSED;
        if (reviewed && !"unsuspend".equalsIgnoreCase(request.action().trim())) {
            throw ApiException.rule("This report was already reviewed.");
        }
        String note = Texts.clean(request.note(), MAX_NOTE, "note");
        Optional<UUID> ownerId = reportTargetService.findOwner(report.getTargetType(), report.getTargetId());

        switch (request.action().trim().toLowerCase()) {
            case "remove" -> {
                reportTargetService.remove(report.getTargetType(), report.getTargetId());
                record(adminId, report, ModerationActionType.REMOVE_CONTENT, report.getTargetType(), report.getTargetId(), note);
                ownerId.ifPresent(this::notifyOwner);
            }
            case "warn" -> {
                UUID owner = ownerId.orElseThrow(() -> ApiException.rule("The reported account no longer exists."));
                record(adminId, report, ModerationActionType.WARN_USER, ReportTarget.USER, owner, note);
                notifyOwner(owner);
            }
            case "suspend" -> {
                UUID owner = ownerId.orElseThrow(() -> ApiException.rule("The reported account no longer exists."));
                suspend(owner, request.suspendedUntil());
                record(adminId, report, ModerationActionType.SUSPEND_USER, ReportTarget.USER, owner, note);
                notifyOwner(owner);
            }
            case "unsuspend" -> {
                UUID owner = ownerId.orElseThrow(() -> ApiException.rule("The reported account no longer exists."));
                unsuspend(owner);
                record(adminId, report, ModerationActionType.UNSUSPEND_USER, ReportTarget.USER, owner, note);
            }
            case "dismiss" -> record(adminId, report, ModerationActionType.DISMISS_REPORT, report.getTargetType(),
                    report.getTargetId(), note);
            default -> throw ApiException.invalid("action must be one of: remove, warn, suspend, unsuspend, dismiss");
        }

        boolean dismissed = "dismiss".equalsIgnoreCase(request.action().trim());
        report.setStatus(dismissed ? ReportStatus.DISMISSED : ReportStatus.RESOLVED);
        report.setReviewedBy(adminId);
        report.setReviewedAt(Instant.now());
        report.setResolutionNote(note);
        reportRepository.saveAndFlush(report);
        notificationService.send(report.getReporterId(), null, NotificationType.REPORT_RESOLVED,
                NotificationTarget.REPORT, report.getId());
        return toResponses(List.of(report)).get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminUserResponse getUser(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(ApiException::notFound);
        return new AdminUserResponse(user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(),
                Enums.value(user.getRole()), Enums.value(user.getStatus()), Ages.group(user.getDateOfBirth()),
                user.getSuspendedUntil(), user.getCreatedAt(),
                reportRepository.findTop50ByTargetTypeAndTargetIdOrderByCreatedAtDesc(ReportTarget.USER, userId).stream()
                        .map(reportMapper::toResponse).toList(),
                actionRepository.findTop50ByTargetTypeAndTargetIdOrderByCreatedAtDesc(ReportTarget.USER, userId).stream()
                        .map(reportMapper::toResponse).toList(),
                user.isVerified(), user.getVerifiedAt(), user.getDeactivatedAt(), user.getDeleteAfter(),
                user.getLastActiveAt());
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<AdminUserRowResponse> listUsers(String query, String status, String verified, String cursor,
                                                      Integer limit) {
        String cleaned = Texts.clean(query, MAX_QUERY, "q");
        String pattern = cleaned == null ? "%" : Texts.likePattern(cleaned);
        String statusFilter = status == null || status.isBlank() ? ANY : requireOneOf(status, USER_STATUSES, "status");
        String verifiedFilter = verified == null || verified.isBlank() ? ANY
                : requireOneOf(verified, Set.of("true", "false"), "verified");
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return CursorPage.of(userRepository.searchForAdmin(pattern, statusFilter, verifiedFilter, from.time(), from.id(),
                        size + 1), size, user -> new Cursor(user.getCreatedAt(), user.getId()), this::toRows);
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<AdminActionResponse> listActions(String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return CursorPage.of(actionRepository.findPage(from.time(), from.id(), size + 1), size,
                action -> new Cursor(action.getCreatedAt(), action.getId()), this::toActionResponses);
    }

    @Override
    @Transactional
    public AdminUserResponse actOnUser(UUID adminId, UUID userId, AdminUserActionRequest request) {
        User user = userRepository.findById(userId).orElseThrow(ApiException::notFound);
        String note = Texts.clean(request.note(), MAX_NOTE, "note");
        switch (request.action().trim().toLowerCase()) {
            case "warn" -> {
                record(adminId, (UUID) null, ModerationActionType.WARN_USER, ReportTarget.USER, userId, note);
                notifyOwner(userId);
            }
            case "suspend" -> {
                if (user.getId().equals(adminId)) {
                    throw ApiException.rule("You cannot suspend your own account.");
                }
                suspend(userId, request.suspendedUntil());
                record(adminId, (UUID) null, ModerationActionType.SUSPEND_USER, ReportTarget.USER, userId, note);
                notifyOwner(userId);
            }
            case "unsuspend" -> {
                if (user.getStatus() != AccountStatus.SUSPENDED) {
                    throw ApiException.rule("This account is not suspended.");
                }
                unsuspend(userId);
                record(adminId, (UUID) null, ModerationActionType.UNSUSPEND_USER, ReportTarget.USER, userId, note);
            }
            case "verify" -> {
                if (!user.isVerified()) {
                    user.setVerified(true);
                    user.setVerifiedAt(Instant.now());
                    userRepository.saveAndFlush(user);
                    notificationService.send(userId, null, NotificationType.ACCOUNT_VERIFIED, NotificationTarget.USER, userId);
                }
                record(adminId, (UUID) null, ModerationActionType.VERIFY_USER, ReportTarget.USER, userId, note);
            }
            case "unverify" -> {
                user.setVerified(false);
                user.setVerifiedAt(null);
                userRepository.saveAndFlush(user);
                record(adminId, (UUID) null, ModerationActionType.UNVERIFY_USER, ReportTarget.USER, userId, note);
            }
            case "force_logout" -> {
                if (user.getId().equals(adminId)) {
                    throw ApiException.rule("Use POST /me/sessions/revoke to log yourself out.");
                }
                deviceTokenRepository.deleteAllOfUser(userId);
                accountService.revokeOtherSessions(userId);
                record(adminId, (UUID) null, ModerationActionType.FORCE_LOGOUT, ReportTarget.USER, userId, note);
            }
            default -> throw ApiException.invalid("action must be one of: warn, suspend, unsuspend, verify, unverify, force_logout");
        }
        return getUser(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminStatsResponse stats() {
        Instant now = Instant.now();
        Instant today = LocalDate.now(CAMBODIA).atStartOfDay(CAMBODIA).toInstant();
        Map<String, Long> byReason = statsRepository.openReportsByReason();
        return new AdminStatsResponse(
                byReason.values().stream().mapToLong(Long::longValue).sum(),
                byReason,
                statsRepository.countUsersCreatedSince(today),
                statsRepository.countUsersCreatedSince(now.minus(Duration.ofDays(7))),
                statsRepository.countUsersActiveSince(now.minus(Duration.ofHours(24))),
                statsRepository.countPostsCreatedSince(today),
                now);
    }

    private List<AdminUserRowResponse> toRows(List<User> users) {
        Map<UUID, String> avatars = mediaService.urls(users.stream().map(User::getProfilePhotoId).toList());
        return users.stream()
                .map(user -> new AdminUserRowResponse(user.getId(), user.getUsername(), user.getDisplayName(),
                        user.getEmail(), avatars.get(user.getProfilePhotoId()), Enums.value(user.getRole()),
                        Enums.value(user.getStatus()), user.isVerified(), user.getSuspendedUntil(),
                        user.getDeleteAfter(), user.getFollowerCount(), user.getPostCount(), user.getLastActiveAt(),
                        user.getCreatedAt()))
                .toList();
    }

    private List<AdminActionResponse> toActionResponses(List<ModerationAction> actions) {
        List<UUID> userIds = new ArrayList<>();
        for (ModerationAction action : actions) {
            if (action.getAdminId() != null) {
                userIds.add(action.getAdminId());
            }
            if (action.getTargetType() == ReportTarget.USER) {
                userIds.add(action.getTargetId());
            }
        }
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(userIds);
        return actions.stream()
                .map(action -> new AdminActionResponse(action.getId(), Enums.value(action.getAction()),
                        action.getAdminId() == null ? null : users.get(action.getAdminId()),
                        Enums.value(action.getTargetType()), action.getTargetId(),
                        action.getTargetType() == ReportTarget.USER ? users.get(action.getTargetId()) : null,
                        action.getReportId(), action.getNote(), action.getCreatedAt()))
                .toList();
    }

    private String requireOneOf(String value, Set<String> allowed, String field) {
        String normalized = value.trim().toLowerCase();
        if (!allowed.contains(normalized)) {
            throw ApiException.invalid(field + " must be one of: " + String.join(", ", allowed.stream().sorted().toList()));
        }
        return normalized;
    }

    private void suspend(UUID userId, Instant until) {
        if (until != null && !until.isAfter(Instant.now())) {
            throw ApiException.rule("suspendedUntil must be in the future.");
        }
        User user = userRepository.findById(userId).orElseThrow(ApiException::notFound);
        if (user.getRole() == UserRole.ADMIN) {
            throw ApiException.rule("An admin account cannot be suspended.");
        }
        user.setStatus(AccountStatus.SUSPENDED);
        user.setSuspendedUntil(until);
        userRepository.saveAndFlush(user);
    }

    private void unsuspend(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(ApiException::notFound);
        boolean wasSuspended = user.getStatus() == AccountStatus.SUSPENDED;
        user.setStatus(AccountStatus.ACTIVE);
        user.setSuspendedUntil(null);
        userRepository.saveAndFlush(user);
        if (wasSuspended) {
            notificationService.send(userId, null, NotificationType.ACCOUNT_RESTORED, NotificationTarget.USER, userId);
        }
    }

    private void record(UUID adminId, Report report, ModerationActionType type, ReportTarget targetType, UUID targetId,
                        String note) {
        record(adminId, report.getId(), type, targetType, targetId, note);
    }

    private void record(UUID adminId, UUID reportId, ModerationActionType type, ReportTarget targetType, UUID targetId,
                        String note) {
        actionRepository.save(ModerationAction.builder()
                .adminId(adminId)
                .reportId(reportId)
                .action(type)
                .targetType(targetType)
                .targetId(targetId)
                .note(note)
                .build());
        log.info("Admin action: admin={} action={} targetType={} targetId={} report={}",
                adminId, type, targetType, targetId, reportId);
    }

    private void notifyOwner(UUID ownerId) {
        notificationService.send(ownerId, null, NotificationType.MODERATION_NOTICE, null, null);
    }

    private List<AdminReportResponse> toResponses(List<Report> reports) {
        List<UUID> userIds = new ArrayList<>();
        List<Optional<UUID>> owners = new ArrayList<>();
        for (Report report : reports) {
            Optional<UUID> owner = reportTargetService.findOwner(report.getTargetType(), report.getTargetId());
            owners.add(owner);
            userIds.add(report.getReporterId());
            owner.ifPresent(userIds::add);
        }
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(userIds.stream().filter(Objects::nonNull).toList());
        List<AdminReportResponse> responses = new ArrayList<>();
        for (int index = 0; index < reports.size(); index++) {
            Report report = reports.get(index);
            responses.add(new AdminReportResponse(
                    reportMapper.toResponse(report),
                    users.get(report.getReporterId()),
                    owners.get(index).map(users::get).orElse(null),
                    reportTargetService.preview(report.getTargetType(), report.getTargetId())));
        }
        return responses;
    }
}
