package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.ConfiguredStartTime;
import com.unical.model.ConfiguredStudyDay;
import com.unical.model.DayOfWeek;
import com.unical.model.SchedulingConfiguration;
import com.unical.util.SchedulingConfigurationTime;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Persists scheduling configurations together with their configured days and start times. */
public final class SchedulingConfigurationRepository extends JdbcRepositorySupport {
    private static final String CONFIGURATION_COLUMNS =
            "configurationId,isActive,createdAt,updatedAt";

    public SchedulingConfigurationRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<SchedulingConfiguration> findById(int configurationId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            Optional<ConfigurationHeader> header = findHeader(c,
                    "SELECT " + CONFIGURATION_COLUMNS
                            + " FROM SchedulingConfigurations WHERE configurationId=?",
                    configurationId);
            if (header.isEmpty()) return Optional.empty();
            return Optional.of(loadConfiguration(c, header.get()));
        } catch (SQLException e) {
            throw failure("find scheduling configuration", e);
        }
    }

    public Optional<SchedulingConfiguration> findActive() {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + CONFIGURATION_COLUMNS
                     + " FROM SchedulingConfigurations WHERE isActive=1")) {
            ConfigurationHeader header = null;
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) {
                    header = readHeader(r);
                    if (r.next()) {
                        throw new SQLException("More than one active scheduling configuration was found");
                    }
                }
            }
            return header == null ? Optional.empty() : Optional.of(loadConfiguration(c, header));
        } catch (SQLException e) {
            throw failure("find active scheduling configuration", e);
        }
    }

    /** Reads and reserves the active row (or its absent key range) for a configuration write. */
    public Optional<SchedulingConfiguration> findActiveForUpdate() {
        requireActiveTransaction();
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + CONFIGURATION_COLUMNS
                     + " FROM SchedulingConfigurations WITH (UPDLOCK,HOLDLOCK) WHERE isActive=1")) {
            ConfigurationHeader header = null;
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) {
                    header = readHeader(r);
                    if (r.next()) throw new SQLException("More than one active scheduling configuration was found");
                }
            }
            return header == null ? Optional.empty() : Optional.of(loadConfiguration(c, header));
        } catch (SQLException e) {
            throw failure("lock active scheduling configuration for update", e);
        }
    }

    /** Reads and reserves a selected configuration before changing its children or active state. */
    public Optional<SchedulingConfiguration> findByIdForUpdate(int configurationId) {
        requireActiveTransaction();
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + CONFIGURATION_COLUMNS
                     + " FROM SchedulingConfigurations WITH (UPDLOCK,HOLDLOCK) WHERE configurationId=?")) {
            p.setInt(1, configurationId);
            ConfigurationHeader header;
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return Optional.empty();
                header = readHeader(r);
            }
            return Optional.of(loadConfiguration(c, header));
        } catch (SQLException e) {
            throw failure("lock scheduling configuration for update", e);
        }
    }

    public List<SchedulingConfiguration> findAll() {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement("SELECT " + CONFIGURATION_COLUMNS
                     + " FROM SchedulingConfigurations ORDER BY configurationId")) {
            List<ConfigurationHeader> headers = new ArrayList<>();
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) headers.add(readHeader(r));
            }

            List<SchedulingConfiguration> configurations = new ArrayList<>();
            for (ConfigurationHeader header : headers) {
                configurations.add(loadConfiguration(c, header));
            }
            return List.copyOf(configurations);
        } catch (SQLException e) {
            throw failure("read scheduling configurations", e);
        }
    }

    /** Inserts a new configuration without children; the SQL schema permits this state. */
    public int insert(SchedulingConfiguration configuration) {
        requireNewConfiguration(configuration);
        return insertParent(configuration);
    }

    /** Inserts a configuration and its child rows atomically. */
    public int insertWithChildren(SchedulingConfiguration configuration,
                                  List<DayOfWeek> studyDays, List<LocalTime> startTimes) {
        requireNewConfiguration(configuration);
        List<DayOfWeek> days = validatedDays(studyDays);
        List<LocalTime> times = validatedTimes(startTimes);
        return inTransaction("insert scheduling configuration and children", c -> {
            int configurationId = insertParent(c, configuration);
            synchronizeStudyDays(c, configurationId, days);
            synchronizeStartTimes(c, configurationId, times);
            return configurationId;
        });
    }

    /** Updates the configuration fields and both child collections in one transaction. */
    public void update(SchedulingConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration");
        Integer configurationId = configuration.configurationId();
        if (configurationId == null) {
            throw new IllegalArgumentException("configurationId is required for update");
        }
        List<DayOfWeek> days = studyDayValues(configuration);
        List<LocalTime> times = startTimeValues(configuration);

        inTransaction("update scheduling configuration", c -> {
            if (configuration.isActive()) {
                deactivateOtherConfigurations(c, configurationId, configuration.updatedAt());
            }
            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE SchedulingConfigurations SET isActive=?,updatedAt=? WHERE configurationId=?")) {
                p.setBoolean(1, configuration.isActive());
                p.setObject(2, configuration.updatedAt());
                p.setInt(3, configurationId);
                if (p.executeUpdate() != 1) {
                    throw new SQLException("Scheduling configuration was not found for update");
                }
            }
            synchronizeStudyDays(c, configurationId, days);
            synchronizeStartTimes(c, configurationId, times);
            return null;
        });
    }

    /** Atomically synchronizes both child collections for an existing configuration. */
    public void replaceChildren(int configurationId, List<DayOfWeek> studyDays,
                                List<LocalTime> startTimes) {
        List<DayOfWeek> days = validatedDays(studyDays);
        List<LocalTime> times = validatedTimes(startTimes);
        inTransaction("replace scheduling configuration children", c -> {
            requireConfigurationExists(c, configurationId);
            synchronizeStudyDays(c, configurationId, days);
            synchronizeStartTimes(c, configurationId, times);
            return null;
        });
    }

    /** Replaces the active configuration atomically; the filtered unique index remains authoritative. */
    public void activate(int configurationId, LocalDateTime updatedAt) {
        Objects.requireNonNull(updatedAt, "updatedAt");
        inTransaction("activate scheduling configuration", c -> {
            requireConfigurationExists(c, configurationId);
            deactivateActiveConfigurations(c, updatedAt);
            try (PreparedStatement p = c.prepareStatement(
                    "UPDATE SchedulingConfigurations SET isActive=1,updatedAt=? WHERE configurationId=?")) {
                p.setObject(1, updatedAt);
                p.setInt(2, configurationId);
                if (p.executeUpdate() != 1) {
                    throw new SQLException("Scheduling configuration was not found for activation");
                }
            }
            return null;
        });
    }

    private int insertParent(SchedulingConfiguration configuration) {
        return insert("INSERT INTO SchedulingConfigurations (isActive,createdAt,updatedAt) VALUES (?,?,?)",
                p -> {
                    p.setBoolean(1, configuration.isActive());
                    p.setObject(2, configuration.createdAt());
                    p.setObject(3, configuration.updatedAt());
                });
    }

    private static int insertParent(Connection c, SchedulingConfiguration configuration) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO SchedulingConfigurations (isActive,createdAt,updatedAt) VALUES (?,?,?)",
                Statement.RETURN_GENERATED_KEYS)) {
            p.setBoolean(1, configuration.isActive());
            p.setObject(2, configuration.createdAt());
            p.setObject(3, configuration.updatedAt());
            if (p.executeUpdate() != 1) {
                throw new SQLException("Scheduling configuration insert did not create exactly one row");
            }
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Database did not return configurationId");
                }
                int id = keys.getInt(1);
                if (keys.wasNull()) {
                    throw new SQLException("Database returned a null configurationId");
                }
                return id;
            }
        }
    }

    private Optional<ConfigurationHeader> findHeader(Connection c, String sql, int configurationId)
            throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, configurationId);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Optional.of(readHeader(r)) : Optional.empty();
            }
        }
    }

    private static ConfigurationHeader readHeader(ResultSet r) throws SQLException {
        LocalDateTime createdAt = r.getObject("createdAt", LocalDateTime.class);
        LocalDateTime updatedAt = r.getObject("updatedAt", LocalDateTime.class);
        if (createdAt == null || updatedAt == null) {
            throw new SQLException("Scheduling configuration timestamps must not be NULL");
        }
        return new ConfigurationHeader(r.getInt("configurationId"), r.getBoolean("isActive"),
                createdAt, updatedAt);
    }

    private SchedulingConfiguration loadConfiguration(Connection c, ConfigurationHeader header)
            throws SQLException {
        List<ConfiguredStudyDay> studyDays = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT studyDayId,configurationId,dayOfWeek FROM ConfiguredStudyDays "
                        + "WHERE configurationId=? ORDER BY studyDayId")) {
            p.setInt(1, header.configurationId());
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    DayOfWeek day;
                    try {
                        day = DayOfWeek.fromDatabase(r.getString("dayOfWeek"));
                    } catch (IllegalArgumentException e) {
                        throw new SQLException("Unexpected ConfiguredStudyDays.dayOfWeek value", e);
                    }
                    studyDays.add(new ConfiguredStudyDay(r.getInt("studyDayId"),
                            r.getInt("configurationId"), day));
                }
            }
        }

        List<ConfiguredStartTime> startTimes = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT startTimeId,configurationId,startTime FROM ConfiguredStartTimes "
                        + "WHERE configurationId=? ORDER BY startTimeId")) {
            p.setInt(1, header.configurationId());
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    LocalTime startTime = r.getObject("startTime", LocalTime.class);
                    if (startTime == null) {
                        throw new SQLException("ConfiguredStartTimes.startTime is NULL");
                    }
                    startTimes.add(new ConfiguredStartTime(r.getInt("startTimeId"),
                            r.getInt("configurationId"), startTime));
                }
            }
        }

        return new SchedulingConfiguration(header.configurationId(), header.isActive(),
                header.createdAt(), header.updatedAt(), studyDays, startTimes);
    }

    private static void synchronizeStudyDays(Connection c, int configurationId,
                                             List<DayOfWeek> requestedDays) throws SQLException {
        Map<DayOfWeek, Integer> existingIds = new HashMap<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT studyDayId,dayOfWeek FROM ConfiguredStudyDays WHERE configurationId=?")) {
            p.setInt(1, configurationId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    try {
                        existingIds.put(DayOfWeek.fromDatabase(r.getString("dayOfWeek")),
                                r.getInt("studyDayId"));
                    } catch (IllegalArgumentException e) {
                        throw new SQLException("Unexpected ConfiguredStudyDays.dayOfWeek value", e);
                    }
                }
            }
        }

        Set<DayOfWeek> requested = new HashSet<>(requestedDays);
        try (PreparedStatement delete = c.prepareStatement(
                "DELETE FROM ConfiguredStudyDays WHERE studyDayId=? AND configurationId=?")) {
            for (Map.Entry<DayOfWeek, Integer> existing : existingIds.entrySet()) {
                if (requested.contains(existing.getKey())) continue;
                delete.setInt(1, existing.getValue());
                delete.setInt(2, configurationId);
                if (delete.executeUpdate() != 1) {
                    throw new SQLException("Configured study day was not found during removal");
                }
            }
        }

        try (PreparedStatement insert = c.prepareStatement(
                "INSERT INTO ConfiguredStudyDays (configurationId,dayOfWeek) VALUES (?,?)")) {
            for (DayOfWeek day : requestedDays) {
                if (existingIds.containsKey(day)) continue;
                insert.setInt(1, configurationId);
                insert.setString(2, day.databaseValue());
                insert.executeUpdate();
            }
        }
    }

    private static void synchronizeStartTimes(Connection c, int configurationId,
                                              List<LocalTime> requestedTimes) throws SQLException {
        Map<LocalTime, Integer> existingIds = new HashMap<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT startTimeId,startTime FROM ConfiguredStartTimes WHERE configurationId=?")) {
            p.setInt(1, configurationId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    LocalTime startTime = r.getObject("startTime", LocalTime.class);
                    if (startTime == null) {
                        throw new SQLException("ConfiguredStartTimes.startTime is NULL");
                    }
                    existingIds.put(normalizeStartTime(startTime), r.getInt("startTimeId"));
                }
            }
        }

        List<LocalTime> normalizedTimes = validatedTimes(requestedTimes);
        Set<LocalTime> requested = new HashSet<>(normalizedTimes);
        try (PreparedStatement delete = c.prepareStatement(
                "DELETE FROM ConfiguredStartTimes WHERE startTimeId=? AND configurationId=?")) {
            for (Map.Entry<LocalTime, Integer> existing : existingIds.entrySet()) {
                if (requested.contains(existing.getKey())) continue;
                delete.setInt(1, existing.getValue());
                delete.setInt(2, configurationId);
                if (delete.executeUpdate() != 1) {
                    throw new SQLException("Configured start time was not found during removal");
                }
            }
        }

        try (PreparedStatement insert = c.prepareStatement(
                "INSERT INTO ConfiguredStartTimes (configurationId,startTime) VALUES (?,?)")) {
            for (LocalTime startTime : normalizedTimes) {
                if (existingIds.containsKey(startTime)) continue;
                insert.setInt(1, configurationId);
                insert.setObject(2, normalizeStartTime(startTime));
                insert.executeUpdate();
            }
        }
    }

    private static List<DayOfWeek> studyDayValues(SchedulingConfiguration configuration) {
        List<DayOfWeek> values = new ArrayList<>();
        for (ConfiguredStudyDay studyDay : configuration.studyDays()) values.add(studyDay.day());
        return validatedDays(values);
    }

    private static List<LocalTime> startTimeValues(SchedulingConfiguration configuration) {
        List<LocalTime> values = new ArrayList<>();
        for (ConfiguredStartTime startTime : configuration.startTimes()) values.add(startTime.startTime());
        return validatedTimes(values);
    }

    private static List<DayOfWeek> validatedDays(List<DayOfWeek> days) {
        Objects.requireNonNull(days, "studyDays");
        List<DayOfWeek> values = List.copyOf(days);
        if (new HashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException("studyDays must not contain duplicate days");
        }
        return values;
    }

    private static List<LocalTime> validatedTimes(List<LocalTime> times) {
        Objects.requireNonNull(times, "startTimes");
        List<LocalTime> values = new ArrayList<>(times.size());
        for (LocalTime time : times) {
            values.add(normalizeStartTime(Objects.requireNonNull(time, "startTime")));
        }
        if (new HashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException(
                    "startTimes must not contain values that are duplicates at SQL TIME(7) precision");
        }
        return List.copyOf(values);
    }

    /** Rounds to the nearest 100 ns supported by SQL Server TIME(7), carrying across seconds and midnight. */
    public static List<DayOfWeek> normalizeStudyDays(List<DayOfWeek> days) {
        return validatedDays(days);
    }

    public static List<LocalTime> normalizeStartTimes(List<LocalTime> times) {
        return validatedTimes(times);
    }

    public static LocalTime normalizeStartTime(LocalTime time) {
        return SchedulingConfigurationTime.normalize(time);
    }

    private <T> T inTransaction(String operation, ConnectionWork<T> work) {
        boolean joined = JdbcConnectionFactory.hasActiveTransaction();
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            if (!joined) c.setAutoCommit(false);
            try {
                T result = work.run(c);
                if (!joined) c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                if (!joined) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    @FunctionalInterface
    private interface ConnectionWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private static void requireNewConfiguration(SchedulingConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration");
        if (configuration.configurationId() != null) {
            throw new IllegalArgumentException("configurationId must be null for insert");
        }
        if (!configuration.studyDays().isEmpty() || !configuration.startTimes().isEmpty()) {
            throw new IllegalArgumentException(
                    "A new configuration must be inserted before its child records");
        }
    }

    private static void requireConfigurationExists(Connection c, int configurationId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT 1 FROM SchedulingConfigurations WHERE configurationId=?")) {
            p.setInt(1, configurationId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) {
                    throw new SQLException("Scheduling configuration " + configurationId + " does not exist");
                }
            }
        }
    }

    private static void requireActiveTransaction() {
        if (!JdbcConnectionFactory.hasActiveTransaction()) {
            throw new IllegalStateException("A transaction is required to lock a scheduling configuration");
        }
    }

    private static void deactivateOtherConfigurations(Connection c, int configurationId,
                                                       LocalDateTime updatedAt) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE SchedulingConfigurations SET isActive=0,updatedAt=? "
                        + "WHERE isActive=1 AND configurationId<>?")) {
            p.setObject(1, updatedAt);
            p.setInt(2, configurationId);
            p.executeUpdate();
        }
    }

    private static void deactivateActiveConfigurations(Connection c, LocalDateTime updatedAt)
            throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "UPDATE SchedulingConfigurations SET isActive=0,updatedAt=? WHERE isActive=1")) {
            p.setObject(1, updatedAt);
            p.executeUpdate();
        }
    }

    private static void rollback(Connection c, Throwable failure) {
        try {
            c.rollback();
        } catch (SQLException rollback) {
            failure.addSuppressed(rollback);
        }
    }

    private record ConfigurationHeader(Integer configurationId, boolean isActive,
                                       LocalDateTime createdAt, LocalDateTime updatedAt) { }
}
