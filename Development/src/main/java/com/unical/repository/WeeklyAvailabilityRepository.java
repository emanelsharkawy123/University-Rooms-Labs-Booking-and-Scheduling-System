package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AvailabilitySlot;
import com.unical.model.DayOfWeek;
import com.unical.model.UserRole;
import com.unical.model.WeeklyAvailability;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Persists instructor availability versions and their time slots. */
public final class WeeklyAvailabilityRepository extends JdbcRepositorySupport {
    private static final String AVAILABILITY_COLUMNS =
            "SELECT availabilityId,instructorId,submittedAt,effectiveFrom,effectiveTo,isCurrent "
                    + "FROM WeeklyAvailabilities ";

    public WeeklyAvailabilityRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<WeeklyAvailability> findById(int availabilityId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginReadTransaction(c);
            try {
                AvailabilityHeader header;
                try (PreparedStatement p = c.prepareStatement(
                        AVAILABILITY_COLUMNS + "WHERE availabilityId=?")) {
                    p.setInt(1, availabilityId);
                    try (ResultSet r = p.executeQuery()) {
                        if (!r.next()) {
                            if (ownsTransaction) c.commit();
                            return Optional.empty();
                        }
                        header = readHeader(r);
                        if (r.next()) throw new SQLException("Availability ID returned more than one row");
                    }
                }
                WeeklyAvailability result = hydrate(header, loadSlots(c, availabilityId));
                if (ownsTransaction) c.commit();
                return Optional.of(result);
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("find weekly availability", e);
        }
    }

    public Optional<WeeklyAvailability> findCurrentByInstructorId(int instructorId) {
        List<WeeklyAvailability> versions = loadByInstructor(instructorId, true);
        if (versions.size() > 1) {
            throw new IllegalStateException("More than one current availability exists for instructor "
                    + instructorId);
        }
        return versions.stream().findFirst();
    }

    public List<WeeklyAvailability> findVersionsByInstructorId(int instructorId) {
        return loadByInstructor(instructorId, false);
    }

    public int insertVersion(WeeklyAvailability availability) {
        requireNewAvailability(availability);
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            beginWriteTransaction(c);
            try {
                requireInstructor(c, availability.instructorId());
                int availabilityId = insertHeader(c, availability, availability.current());
                insertSlots(c, availabilityId, availability.slots());
                c.commit();
                return availabilityId;
            } catch (SQLException | RuntimeException e) {
                rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("insert weekly availability version and slots", e);
        }
    }

    public int replaceCurrent(WeeklyAvailability availability) {
        requireNewAvailability(availability);
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginWriteTransaction(c);
            try {
                requireInstructor(c, availability.instructorId());
                Integer previousId = findCurrentId(c, availability.instructorId());
                if (previousId != null) {
                    try (PreparedStatement p = c.prepareStatement(
                            "UPDATE WeeklyAvailabilities SET isCurrent=0,effectiveTo=? "
                                    + "WHERE availabilityId=? AND instructorId=? AND isCurrent=1")) {
                        LocalDate priorEnd = availability.effectiveFrom().minusDays(1);
                        p.setObject(1, priorEnd);
                        p.setInt(2, previousId);
                        p.setInt(3, availability.instructorId());
                        if (p.executeUpdate() != 1) {
                            throw new SQLException("Current availability was not found during replacement");
                        }
                    }
                }
                int availabilityId = insertHeader(c, availability, true);
                insertSlots(c, availabilityId, availability.slots());
                if (ownsTransaction) c.commit();
                return availabilityId;
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("replace current weekly availability", e);
        }
    }

    private List<WeeklyAvailability> loadByInstructor(int instructorId, boolean currentOnly) {
        String condition = currentOnly ? "WHERE instructorId=? AND isCurrent=1 "
                : "WHERE instructorId=? ";
        try (Connection c = JdbcConnectionFactory.openConnection(config)) {
            boolean ownsTransaction = !JdbcConnectionFactory.hasActiveTransaction();
            if (ownsTransaction) beginReadTransaction(c);
            try {
                List<AvailabilityHeader> headers = new ArrayList<>();
                try (PreparedStatement p = c.prepareStatement(
                        AVAILABILITY_COLUMNS + condition + "ORDER BY effectiveFrom,availabilityId")) {
                    p.setInt(1, instructorId);
                    try (ResultSet r = p.executeQuery()) {
                        while (r.next()) headers.add(readHeader(r));
                    }
                }

                Map<Integer, List<AvailabilitySlot>> slotsByAvailability = new HashMap<>();
                String slotSql = "SELECT s.availabilityId,s.slotId,s.dayOfWeek,s.startTime,s.endTime "
                        + "FROM AvailabilitySlots s JOIN WeeklyAvailabilities a "
                        + "ON a.availabilityId=s.availabilityId WHERE a.instructorId=? "
                        + (currentOnly ? "AND a.isCurrent=1 " : "")
                        + "ORDER BY s.availabilityId,s.slotId";
                try (PreparedStatement slotQuery = c.prepareStatement(slotSql)) {
                    slotQuery.setInt(1, instructorId);
                    try (ResultSet r = slotQuery.executeQuery()) {
                        while (r.next()) {
                            int availabilityId = r.getInt("availabilityId");
                            slotsByAvailability.computeIfAbsent(availabilityId, ignored -> new ArrayList<>())
                                    .add(readSlot(r));
                        }
                    }
                }

                List<WeeklyAvailability> values = new ArrayList<>(headers.size());
                for (AvailabilityHeader header : headers) {
                    values.add(hydrate(header,
                            slotsByAvailability.getOrDefault(header.availabilityId(), List.of())));
                }
                if (ownsTransaction) c.commit();
                return List.copyOf(values);
            } catch (SQLException | RuntimeException e) {
                if (ownsTransaction) rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("read weekly availability versions", e);
        }
    }

    private static AvailabilityHeader readHeader(ResultSet r) throws SQLException {
        int availabilityId = r.getInt("availabilityId");
        if (r.wasNull()) throw new SQLException("WeeklyAvailabilities.availabilityId is NULL");
        int instructorId = r.getInt("instructorId");
        if (r.wasNull()) throw new SQLException("WeeklyAvailabilities.instructorId is NULL");
        LocalDateTime submittedAt = r.getObject("submittedAt", LocalDateTime.class);
        Date effectiveFrom = r.getDate("effectiveFrom");
        Date effectiveTo = r.getDate("effectiveTo");
        boolean current = r.getBoolean("isCurrent");
        if (r.wasNull()) throw new SQLException("WeeklyAvailabilities.isCurrent is NULL");
        if (submittedAt == null) throw new SQLException("WeeklyAvailabilities.submittedAt is NULL");
        if (effectiveFrom == null) throw new SQLException("WeeklyAvailabilities.effectiveFrom is NULL");
        return new AvailabilityHeader(availabilityId, instructorId, submittedAt,
                effectiveFrom.toLocalDate(), effectiveTo == null ? null : effectiveTo.toLocalDate(), current);
    }

    private static AvailabilitySlot readSlot(ResultSet r) throws SQLException {
        int slotId = r.getInt("slotId");
        if (r.wasNull()) throw new SQLException("AvailabilitySlots.slotId is NULL");
        String databaseDay = r.getString("dayOfWeek");
        DayOfWeek day;
        try {
            day = DayOfWeek.fromDatabase(databaseDay);
        } catch (IllegalArgumentException e) {
            throw new SQLException("Unexpected AvailabilitySlots.dayOfWeek value: " + databaseDay, e);
        }
        LocalTime startTime = r.getObject("startTime", LocalTime.class);
        LocalTime endTime = r.getObject("endTime", LocalTime.class);
        if (startTime == null) throw new SQLException("AvailabilitySlots.startTime is NULL");
        if (endTime == null) throw new SQLException("AvailabilitySlots.endTime is NULL");
        try {
            return new AvailabilitySlot(slotId, day, normalizeSqlTime(startTime), normalizeSqlTime(endTime));
        } catch (IllegalArgumentException e) {
            throw new SQLException("Invalid AvailabilitySlots row " + slotId, e);
        }
    }

    private List<AvailabilitySlot> loadSlots(Connection c, int availabilityId) throws SQLException {
        List<AvailabilitySlot> slots = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT slotId,dayOfWeek,startTime,endTime FROM AvailabilitySlots "
                        + "WHERE availabilityId=? ORDER BY slotId")) {
            p.setInt(1, availabilityId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) slots.add(readSlot(r));
            }
        }
        return List.copyOf(slots);
    }

    private static WeeklyAvailability hydrate(AvailabilityHeader header, List<AvailabilitySlot> slots) {
        return new WeeklyAvailability(header.availabilityId(), header.instructorId(),
                header.submittedAt(), header.effectiveFrom(), header.effectiveTo(),
                header.current(), slots);
    }

    private static void requireNewAvailability(WeeklyAvailability availability) {
        Objects.requireNonNull(availability, "availability");
        if (availability.availabilityId() != null) {
            throw new IllegalArgumentException("availabilityId must be null for a new availability version");
        }
    }

    private static void beginWriteTransaction(Connection c) throws SQLException {
        c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        c.setAutoCommit(false);
    }

    private static void beginReadTransaction(Connection c) throws SQLException {
        c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
        c.setAutoCommit(false);
    }

    private static void requireInstructor(Connection c, int instructorId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT userType FROM Users WITH (UPDLOCK,HOLDLOCK) WHERE userId=?")) {
            p.setInt(1, instructorId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new SQLException("Instructor user " + instructorId + " does not exist");
                String databaseRole = r.getString("userType");
                UserRole role;
                try {
                    role = UserRole.fromDatabase(databaseRole);
                } catch (IllegalArgumentException e) {
                    throw new SQLException("Unexpected Users.userType for user " + instructorId
                            + ": " + databaseRole, e);
                }
                if (role != UserRole.DOCTOR && role != UserRole.LAB_SUPERVISOR) {
                    throw new SQLException("User " + instructorId + " is not an Instructor");
                }
            }
        }
    }

    private static Integer findCurrentId(Connection c, int instructorId) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "SELECT availabilityId FROM WeeklyAvailabilities WITH (UPDLOCK,HOLDLOCK) "
                        + "WHERE instructorId=? AND isCurrent=1")) {
            p.setInt(1, instructorId);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return null;
                int availabilityId = r.getInt("availabilityId");
                if (r.wasNull()) throw new SQLException("Current availability ID is NULL");
                if (r.next()) {
                    throw new SQLException("More than one current availability exists for instructor "
                            + instructorId);
                }
                return availabilityId;
            }
        }
    }

    private static int insertHeader(Connection c, WeeklyAvailability availability, boolean current)
            throws SQLException {
        boolean useSubmittedAt = availability.submittedAt() != null;
        String columns = useSubmittedAt
                ? "instructorId,submittedAt,effectiveFrom,effectiveTo,isCurrent"
                : "instructorId,effectiveFrom,effectiveTo,isCurrent";
        String values = useSubmittedAt ? "VALUES (?,?,?,?,?)" : "VALUES (?,?,?,?)";
        String sql = "INSERT INTO WeeklyAvailabilities (" + columns + ") " + values;
        try (PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int index = 1;
            p.setInt(index++, availability.instructorId());
            if (useSubmittedAt) p.setObject(index++, availability.submittedAt());
            p.setDate(index++, Date.valueOf(availability.effectiveFrom()));
            if (availability.effectiveTo() == null) p.setNull(index++, Types.DATE);
            else p.setDate(index++, Date.valueOf(availability.effectiveTo()));
            p.setBoolean(index, current);
            if (p.executeUpdate() != 1) {
                throw new SQLException("Availability insert did not create exactly one row");
            }
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Database did not return availabilityId");
                int availabilityId = keys.getInt(1);
                if (keys.wasNull()) throw new SQLException("Database returned a null availabilityId");
                return availabilityId;
            }
        }
    }

    private static void insertSlots(Connection c, int availabilityId, List<AvailabilitySlot> slots)
            throws SQLException {
        try (PreparedStatement p = c.prepareStatement(
                "INSERT INTO AvailabilitySlots (availabilityId,dayOfWeek,startTime,endTime) "
                        + "VALUES (?,?,?,?)")) {
            for (AvailabilitySlot slot : slots) {
                p.setInt(1, availabilityId);
                p.setString(2, slot.day().databaseValue());
                p.setObject(3, normalizeSqlTime(slot.startTime()));
                p.setObject(4, normalizeSqlTime(slot.endTime()));
                if (p.executeUpdate() != 1) {
                    throw new SQLException("Availability slot insert did not create exactly one row");
                }
            }
        }
    }

    /** Rounds LocalTime to SQL Server TIME(7)'s nearest 100 ns, carrying across seconds and midnight. */
    private static LocalTime normalizeSqlTime(LocalTime time) {
        int roundedNanos = ((time.getNano() + 50) / 100) * 100;
        if (roundedNanos == 1_000_000_000) return time.withNano(0).plusSeconds(1);
        return time.withNano(roundedNanos);
    }

    private static void rollback(Connection c, Throwable failure) {
        try {
            c.rollback();
        } catch (SQLException rollback) {
            failure.addSuppressed(rollback);
        }
    }

    private record AvailabilityHeader(Integer availabilityId, Integer instructorId,
                                      LocalDateTime submittedAt, LocalDate effectiveFrom,
                                      LocalDate effectiveTo, boolean current) { }
}
