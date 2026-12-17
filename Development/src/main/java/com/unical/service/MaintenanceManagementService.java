package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.Admin;
import com.unical.model.AllocationStatus;
import com.unical.model.AuditLog;
import com.unical.model.MaintenancePeriod;
import com.unical.model.OccurrenceStatus;
import com.unical.model.ResourceAllocation;
import com.unical.model.Session;
import com.unical.model.SessionOccurrence;
import com.unical.model.User;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.MaintenancePeriodRepository;
import com.unical.repository.ResourceAllocationRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.SessionRepository;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Admin maintenance management and read-only reporting of impacted scheduled sessions. */
public final class MaintenanceManagementService {
    private static final ZoneId EGYPT_ZONE = ZoneId.of("Africa/Cairo");
    private static final int SESSION_DURATION_MINUTES = 120;
    private final MaintenancePeriodRepository maintenance;
    private final ResourceRepository resources;
    private final ResourceAllocationRepository allocations;
    private final SessionOccurrenceRepository occurrences;
    private final SessionRepository sessions;
    private final AuditLogRepository auditLogs;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;

    public MaintenanceManagementService(MaintenancePeriodRepository maintenance, ResourceRepository resources,
                                        ResourceAllocationRepository allocations,
                                        SessionOccurrenceRepository occurrences, SessionRepository sessions,
                                        AuditLogRepository auditLogs, AuthorizationService authorization) {
        this(maintenance, resources, allocations, occurrences, sessions, auditLogs, authorization,
                new JdbcTransactionManager(maintenance.databaseConfig()));
    }

    public MaintenanceManagementService(MaintenancePeriodRepository maintenance, ResourceRepository resources,
                                        ResourceAllocationRepository allocations,
                                        SessionOccurrenceRepository occurrences, SessionRepository sessions,
                                        AuditLogRepository auditLogs, AuthorizationService authorization,
                                        JdbcTransactionManager transactions) {
        this.maintenance = Objects.requireNonNull(maintenance, "maintenance");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.allocations = Objects.requireNonNull(allocations, "allocations");
        this.occurrences = Objects.requireNonNull(occurrences, "occurrences");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.auditLogs = Objects.requireNonNull(auditLogs, "auditLogs");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public List<MaintenancePeriod> findByResourceId(int resourceId) {
        requireAdmin();
        return maintenance.findByResourceId(resourceId);
    }

    public int create(int resourceId, LocalDateTime startDateTime, LocalDateTime endDateTime,
                      String description) {
        Admin admin = requireAdmin();
        resources.findById(resourceId).orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
        LocalDateTime now = LocalDateTime.now(EGYPT_ZONE);
        MaintenancePeriod period = new MaintenancePeriod(null, resourceId, startDateTime, endDateTime,
                description, admin.userId(), now);
        return transactions.execute(() -> {
            int id = maintenance.insert(period);
            auditLogs.insert(new AuditLog(null, admin.userId(), "CreateMaintenancePeriod",
                    "MaintenancePeriod", id, null, period.toString(), now));
            return id;
        });
    }

    public void update(int maintenanceId, int resourceId, LocalDateTime startDateTime,
                       LocalDateTime endDateTime, String description) {
        Admin admin = requireAdmin();
        transactions.execute(() -> {
            MaintenancePeriod previous = maintenance.findById(maintenanceId)
                    .orElseThrow(() -> new IllegalArgumentException("Maintenance period does not exist"));
            resources.findById(resourceId).orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
            MaintenancePeriod updated = new MaintenancePeriod(maintenanceId, resourceId,
                    startDateTime, endDateTime, description, previous.createdByAdminId(), previous.createdAt());
            maintenance.update(updated);
            auditLogs.insert(new AuditLog(null, admin.userId(), "UpdateMaintenancePeriod",
                    "MaintenancePeriod", maintenanceId, previous.toString(), updated.toString(),
                    LocalDateTime.now(EGYPT_ZONE)));
            return null;
        });
    }

    /** Returns affected scheduled occurrences; recording maintenance never cancels them automatically. */
    public List<AffectedSession> findAffectedSessions(int maintenanceId) {
        requireAdmin();
        MaintenancePeriod period = maintenance.findById(maintenanceId)
                .orElseThrow(() -> new IllegalArgumentException("Maintenance period does not exist"));
        List<AffectedSession> affected = new ArrayList<>();
        for (ResourceAllocation allocation : allocations.findByResourceId(period.resourceId())) {
            if (allocation.status() != AllocationStatus.Active) continue;
            SessionOccurrence occurrence = occurrences.findById(allocation.occurrenceId()).orElse(null);
            if (occurrence == null || occurrence.status() != OccurrenceStatus.Scheduled) continue;
            LocalDateTime sessionStart = LocalDateTime.of(occurrence.occurrenceDate(), occurrence.startTime());
            LocalDateTime sessionEnd = sessionStart.plusMinutes(SESSION_DURATION_MINUTES);
            if (!sessionStart.isBefore(period.endDateTime()) || !period.startDateTime().isBefore(sessionEnd)) continue;
            Session session = sessions.findById(occurrence.sessionId()).orElse(null);
            if (session != null) affected.add(new AffectedSession(session, occurrence, allocation));
        }
        return List.copyOf(affected);
    }

    private Admin requireAdmin() {
        User actor = authorization.requireAdminForUserManagement();
        if (!(actor instanceof Admin admin)) throw new SecurityException("An Admin account is required");
        return admin;
    }

    public record AffectedSession(Session session, SessionOccurrence occurrence,
                                  ResourceAllocation allocation) { }
}
