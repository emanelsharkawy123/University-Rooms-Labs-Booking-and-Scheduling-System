package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.Admin;
import com.unical.model.AuditLog;
import com.unical.model.ConfiguredStartTime;
import com.unical.model.ConfiguredStudyDay;
import com.unical.model.DayOfWeek;
import com.unical.model.SchedulingConfiguration;
import com.unical.model.User;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.SchedulingConfigurationRepository;
import com.unical.util.SchedulingConfigurationTime;
import java.time.LocalTime;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Admin-facing management of scheduling configuration versions and values. */
public final class SchedulingConfigurationService {
    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    private final SchedulingConfigurationRepository configurations;
    private final AuthorizationService authorization;
    private final AuditLogRepository auditLogs;
    private final JdbcTransactionManager transactions;

    public SchedulingConfigurationService(SchedulingConfigurationRepository configurations,
                                          AuthorizationService authorization) {
        this(configurations, authorization,
                new AuditLogRepository(Objects.requireNonNull(configurations).databaseConfig()),
                new JdbcTransactionManager(configurations.databaseConfig()));
    }

    public SchedulingConfigurationService(SchedulingConfigurationRepository configurations,
                                          AuthorizationService authorization,
                                          AuditLogRepository auditLogs,
                                          JdbcTransactionManager transactions) {
        this.configurations = Objects.requireNonNull(configurations, "configurations");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.auditLogs = Objects.requireNonNull(auditLogs, "auditLogs");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public Optional<SchedulingConfiguration> findById(int configurationId) {
        requireAdmin();
        return configurations.findById(configurationId);
    }

    public Optional<SchedulingConfiguration> findActive() {
        requireAdmin();
        return configurations.findActive();
    }

    public List<SchedulingConfiguration> findAll() {
        requireAdmin();
        return configurations.findAll();
    }

    /** Creates an inactive configuration with the supplied child values. */
    public int create(List<DayOfWeek> studyDays, List<LocalTime> startTimes) {
        Admin admin = requireAdmin();
        List<DayOfWeek> days = SchedulingConfigurationRepository.normalizeStudyDays(studyDays);
        List<LocalTime> times = SchedulingConfigurationRepository.normalizeStartTimes(startTimes);
        requireNonEmpty(days, times);
        LocalDateTime now = LocalDateTime.now(CAIRO);
        return transactions.execute(() -> {
            SchedulingConfiguration configuration = new SchedulingConfiguration(
                    null, false, now, now, List.of(), List.of());
            int id = configurations.insertWithChildren(configuration, days, times);
            writeAudit(admin, "CreateSchedulingConfiguration", id, null,
                    configurationValues(id, false, days, times), now);
            return id;
        });
    }

    /** Replaces both child collections atomically while preserving unchanged child row IDs. */
    public void replaceValues(int configurationId, List<DayOfWeek> studyDays,
                              List<LocalTime> startTimes) {
        Admin admin = requireAdmin();
        List<DayOfWeek> days = SchedulingConfigurationRepository.normalizeStudyDays(studyDays);
        List<LocalTime> times = SchedulingConfigurationRepository.normalizeStartTimes(startTimes);
        requireNonEmpty(days, times);
        LocalDateTime now = LocalDateTime.now(CAIRO);
        transactions.executeSerializable(() -> {
            Optional<SchedulingConfiguration> active = configurations.findActiveForUpdate();
            SchedulingConfiguration previous = active
                    .filter(configuration -> configuration.configurationId().equals(configurationId))
                    .orElseGet(() -> configurations.findByIdForUpdate(configurationId)
                            .orElseThrow(() -> new IllegalArgumentException("Scheduling configuration does not exist")));
            configurations.replaceChildren(configurationId, days, times);
            writeAudit(admin, "UpdateSchedulingConfiguration", configurationId,
                    configurationValues(previous),
                    configurationValues(configurationId, previous.isActive(), days, times), now);
            return null;
        });
    }

    /** Activates the selected configuration and deactivates any prior active configuration atomically. */
    public void activate(int configurationId) {
        Admin admin = requireAdmin();
        LocalDateTime now = LocalDateTime.now(CAIRO);
        transactions.executeSerializable(() -> {
            Optional<SchedulingConfiguration> currentlyActive = configurations.findActiveForUpdate();
            SchedulingConfiguration selected = currentlyActive
                    .filter(configuration -> configuration.configurationId().equals(configurationId))
                    .orElseGet(() -> configurations.findByIdForUpdate(configurationId)
                            .orElseThrow(() -> new IllegalArgumentException("Scheduling configuration does not exist")));
            if (currentlyActive.isPresent() && !currentlyActive.get().configurationId().equals(configurationId)) {
                SchedulingConfiguration previous = currentlyActive.get();
                writeAudit(admin, "DeactivateSchedulingConfiguration", previous.configurationId(),
                        configurationValues(previous),
                        configurationValues(previous.configurationId(), false,
                                days(previous), times(previous)), now);
            }
            configurations.activate(configurationId, now);
            writeAudit(admin, "ActivateSchedulingConfiguration", configurationId,
                    configurationValues(selected),
                    configurationValues(configurationId, true, days(selected), times(selected)), now);
            return null;
        });
    }

    /** Saves and activates the configured values atomically, including their audit record. */
    public int saveActive(List<DayOfWeek> studyDays, List<LocalTime> startTimes) {
        Admin admin = requireAdmin();
        List<DayOfWeek> days = SchedulingConfigurationRepository.normalizeStudyDays(studyDays);
        List<LocalTime> times = SchedulingConfigurationRepository.normalizeStartTimes(startTimes);
        if (days.isEmpty()) throw new IllegalArgumentException("Select at least one study day");
        if (times.isEmpty()) throw new IllegalArgumentException("Add at least one start time");

        LocalDateTime now = LocalDateTime.now(CAIRO);
        return transactions.executeSerializable(() -> {
            Optional<SchedulingConfiguration> active = configurations.findActiveForUpdate();
            if (active.isEmpty()) {
                SchedulingConfiguration initial = new SchedulingConfiguration(
                        null, true, now, now, List.of(), List.of());
                int id = configurations.insertWithChildren(initial, days, times);
                writeAudit(admin, "CreateSchedulingConfiguration", id, null,
                        configurationValues(id, true, days, times), now);
                return id;
            }

            SchedulingConfiguration previous = active.get();
            int id = previous.configurationId();
            SchedulingConfiguration updated = new SchedulingConfiguration(id, true,
                    previous.createdAt(), now, studyDayRows(id, days), startTimeRows(id, times));
            configurations.update(updated);
            writeAudit(admin, "UpdateSchedulingConfiguration", id,
                    configurationValues(previous), configurationValues(updated), now);
            return id;
        });
    }

    public static LocalTime parseStartTime(String value) {
        return SchedulingConfigurationTime.parse(value);
    }

    private static void requireNonEmpty(List<DayOfWeek> days, List<LocalTime> times) {
        if (days.isEmpty()) throw new IllegalArgumentException("Select at least one study day");
        if (times.isEmpty()) throw new IllegalArgumentException("Add at least one start time");
    }

    private Admin requireAdmin() {
        User actor = authorization.requireAdminForUserManagement();
        if (!(actor instanceof Admin admin) || admin.userId() == null) {
            throw new SecurityException("An authenticated Admin account with a persisted user ID is required");
        }
        return admin;
    }

    private void writeAudit(Admin admin, String action, int configurationId,
                            String previous, String next, LocalDateTime at) {
        auditLogs.insert(new AuditLog(null, admin.userId(), action, "SchedulingConfiguration",
                configurationId, previous, next, at));
    }

    private static String configurationValues(SchedulingConfiguration configuration) {
        return configurationValues(configuration.configurationId(), configuration.isActive(),
                days(configuration), times(configuration));
    }

    private static String configurationValues(Integer configurationId, boolean active,
                                              List<DayOfWeek> days, List<LocalTime> times) {
        return "configurationId=" + configurationId + ";isActive=" + active
                + ";studyDays=" + days.stream().map(DayOfWeek::databaseValue).toList()
                + ";startTimes=" + times;
    }

    private static List<DayOfWeek> days(SchedulingConfiguration configuration) {
        return configuration.studyDays().stream().map(value -> value.day()).toList();
    }

    private static List<LocalTime> times(SchedulingConfiguration configuration) {
        return configuration.startTimes().stream().map(value -> value.startTime()).toList();
    }

    private static List<ConfiguredStudyDay> studyDayRows(Integer configurationId, List<DayOfWeek> days) {
        List<ConfiguredStudyDay> rows = new ArrayList<>();
        for (DayOfWeek day : days) rows.add(new ConfiguredStudyDay(null, configurationId, day));
        return rows;
    }

    private static List<ConfiguredStartTime> startTimeRows(Integer configurationId, List<LocalTime> times) {
        List<ConfiguredStartTime> rows = new ArrayList<>();
        for (LocalTime time : times) rows.add(new ConfiguredStartTime(null, configurationId, time));
        return rows;
    }
}
