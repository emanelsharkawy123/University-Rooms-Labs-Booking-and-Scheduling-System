package com.unical.service;

import com.unical.config.DatabaseConfig;
import com.unical.model.AccountStatus;
import com.unical.model.AuditLog;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.Request;
import com.unical.model.RequestStatus;
import com.unical.model.Resource;
import com.unical.model.Semester;
import com.unical.model.SessionRequest;
import com.unical.model.Timetable;
import com.unical.model.TimetableStatus;
import com.unical.model.User;
import com.unical.model.UserRole;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.AvailabilityChangeRequestRepository;
import com.unical.repository.NotificationRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.SemesterRepository;
import com.unical.repository.SessionRequestRepository;
import com.unical.repository.TimetableRepository;
import com.unical.repository.UserRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Database-backed, Admin-authorized read model for the Admin Dashboard. */
public final class AdminDashboardService {
    private final AuthorizationService authorization;
    private final UserRepository users;
    private final SemesterRepository semesters;
    private final TimetableRepository timetables;
    private final ResourceRepository resources;
    private final NotificationRepository notifications;
    private final AuditLogRepository auditLogs;
    private final RequestQueryService requestQueries;

    public AdminDashboardService(DatabaseConfig config, SessionManager sessions) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(sessions, "sessions");
        users = new UserRepository(config);
        authorization = new AuthorizationService(sessions, users);
        semesters = new SemesterRepository(config);
        timetables = new TimetableRepository(config);
        resources = new ResourceRepository(config);
        notifications = new NotificationRepository(config);
        auditLogs = new AuditLogRepository(config);
        requestQueries = new RequestQueryService(new SessionRequestRepository(config),
                new AvailabilityChangeRequestRepository(config), authorization);
    }

    public DashboardData load() {
        User sessionAdmin = authorization.requireAdminForUserManagement();
        if (sessionAdmin.userId() == null) throw new SecurityException("Admin session has no persisted user ID");
        User admin = users.findById(sessionAdmin.userId())
                .orElseThrow(() -> new SecurityException("The authenticated Admin account no longer exists"));
        if (admin.role() != UserRole.ADMIN || admin.accountStatus() != AccountStatus.ACTIVE) {
            throw new SecurityException("The authenticated Admin account is no longer active");
        }

        List<Semester> semesterRows = semesters.findAll();
        List<Timetable> timetableRows = timetables.findAll();
        List<User> userRows = users.findAll();
        Map<Integer, String> userNames = userRows.stream().filter(user -> user.userId() != null)
                .collect(Collectors.toMap(User::userId, User::fullName, (first, ignored) -> first));
        List<Resource> resourceRows = resources.findAll();
        List<Request> requestRows = requestQueries.findVisibleRequests();
        List<AuditLog> auditRows = auditLogs.findAll();
        int unreadCount = notifications.findUnreadByRecipientUserId(admin.userId()).size();

        List<PendingRequestRow> pendingRows = requestRows.stream()
                .filter(request -> request.status() == RequestStatus.Pending)
                .sorted(Comparator.comparing(Request::submittedAt).thenComparing(Request::requestId).reversed())
                .map(AdminDashboardService::pendingRow).toList();
        List<AuditActivity> recentActivity = new ArrayList<>();
        auditRows.stream().sorted(Comparator.comparing(AuditLog::performedAt)
                        .thenComparing(AuditLog::auditLogId).reversed())
                .limit(3).forEach(entry -> recentActivity.add(new AuditActivity(entry.action(), entry.entityType(),
                        entry.entityId(), userNames.getOrDefault(entry.userId(), "User #" + entry.userId()),
                        entry.performedAt())));

        return new DashboardData(admin, List.copyOf(semesterRows), List.copyOf(timetableRows),
                (int) userRows.stream().filter(user -> user.accountStatus() == AccountStatus.ACTIVE).count(),
                (int) resourceRows.stream().filter(Resource::active).count(),
                requestRows.stream().filter(request -> request.status() == RequestStatus.Pending).count(),
                unreadCount, List.copyOf(pendingRows), List.copyOf(recentActivity));
    }

    private static PendingRequestRow pendingRow(Request request) {
        String type = request instanceof SessionRequest sessionRequest
                ? requestTypeLabel(sessionRequest.requestType())
                : request instanceof AvailabilityChangeRequest ? "Availability Change" : "Request";
        return new PendingRequestRow(request.requestId(), type, request.submittedBy().fullName(), request.submittedAt());
    }

    private static String requestTypeLabel(com.unical.model.SessionRequestType type) {
        return switch (type) {
            case AdditionalSession -> "Additional Session";
            case SessionModification -> "Session Modification";
            case ResourceChange -> "Resource Change";
            case OccurrenceCancellation -> "Occurrence Cancellation";
            case ReplacementSession -> "Replacement Session";
        };
    }

    public record DashboardData(User admin, List<Semester> semesters, List<Timetable> timetables,
                                int activeUsers, int activeResources, long pendingRequests,
                                int unreadNotifications, List<PendingRequestRow> pendingRows,
                                List<AuditActivity> recentActivity) { }
    public record PendingRequestRow(Integer requestId, String type, String submittedBy,
                                    java.time.LocalDateTime submittedAt) { }
    public record AuditActivity(String action, String entityType, Integer entityId, String actor,
                                java.time.LocalDateTime performedAt) { }
}
