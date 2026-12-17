package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.StudentGroupMembership;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists student group membership records without deleting their history. */
public final class StudentGroupMembershipRepository extends JdbcRepositorySupport {
    private static final String COLUMNS =
            "membershipId,studentId,groupId,semesterId,startDate,endDate,isActive";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM StudentGroupMembership ";

    public StudentGroupMembershipRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<StudentGroupMembership> findById(int membershipId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(SELECT + "WHERE membershipId=?")) {
            p.setInt(1, membershipId);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? Optional.of(map(r)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw failure("find student group membership", e);
        }
    }

    public List<StudentGroupMembership> findByStudentId(int studentId) {
        return query(SELECT + "WHERE studentId=? ORDER BY startDate,membershipId", studentId);
    }

    public List<StudentGroupMembership> findByStudentIdAndSemesterId(int studentId, int semesterId) {
        return query(SELECT + "WHERE studentId=? AND semesterId=? ORDER BY startDate,membershipId",
                studentId, semesterId);
    }

    public List<StudentGroupMembership> findByGroupIdAndSemesterId(int groupId, int semesterId) {
        return query(SELECT + "WHERE groupId=? AND semesterId=? ORDER BY startDate,membershipId",
                groupId, semesterId);
    }

    public int insert(StudentGroupMembership membership) {
        Objects.requireNonNull(membership, "membership");
        requireStartDate(membership);
        String sql = "INSERT INTO StudentGroupMembership "
                + "(studentId,groupId,semesterId,startDate,endDate,isActive) VALUES (?,?,?,?,?,?)";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            p.setInt(1, membership.studentId());
            p.setInt(2, membership.groupId());
            p.setInt(3, membership.semesterId());
            p.setDate(4, Date.valueOf(membership.startDate()));
            setNullableDate(p, 5, membership.endDate());
            p.setBoolean(6, membership.active());
            if (p.executeUpdate() != 1) {
                throw new SQLException("Student group membership insert did not create exactly one row");
            }
            try (ResultSet keys = p.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Database did not return membershipId");
                int membershipId = keys.getInt(1);
                if (keys.wasNull()) throw new SQLException("Database returned a null membershipId");
                return membershipId;
            }
        } catch (SQLException e) {
            throw failure("insert student group membership", e);
        }
    }

    public void update(StudentGroupMembership membership) {
        Objects.requireNonNull(membership, "membership");
        if (membership.membershipId() == null) {
            throw new IllegalArgumentException("membershipId is required for update");
        }
        requireStartDate(membership);
        String sql = "UPDATE StudentGroupMembership SET endDate=?,isActive=? WHERE membershipId=?";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            setNullableDate(p, 1, membership.endDate());
            p.setBoolean(2, membership.active());
            p.setInt(3, membership.membershipId());
            if (p.executeUpdate() != 1) {
                throw new SQLException("Student group membership " + membership.membershipId()
                        + " was not found for update");
            }
        } catch (SQLException e) {
            throw failure("update student group membership", e);
        }
    }

    private List<StudentGroupMembership> query(String sql, int firstParameter) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, firstParameter);
            try (ResultSet r = p.executeQuery()) {
                List<StudentGroupMembership> values = new ArrayList<>();
                while (r.next()) values.add(map(r));
                return List.copyOf(values);
            }
        } catch (SQLException e) {
            throw failure("read student group memberships", e);
        }
    }

    private List<StudentGroupMembership> query(String sql, int firstParameter, int secondParameter) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, firstParameter);
            p.setInt(2, secondParameter);
            try (ResultSet r = p.executeQuery()) {
                List<StudentGroupMembership> values = new ArrayList<>();
                while (r.next()) values.add(map(r));
                return List.copyOf(values);
            }
        } catch (SQLException e) {
            throw failure("read student group memberships", e);
        }
    }

    private static StudentGroupMembership map(ResultSet r) throws SQLException {
        int membershipId = r.getInt("membershipId");
        int studentId = r.getInt("studentId");
        int groupId = r.getInt("groupId");
        int semesterId = r.getInt("semesterId");
        Date startDate = r.getDate("startDate");
        Date endDate = r.getDate("endDate");
        boolean active = r.getBoolean("isActive");
        if (r.wasNull()) throw new SQLException("StudentGroupMembership.isActive is NULL");
        if (startDate == null) throw new SQLException("StudentGroupMembership.startDate is NULL");
        return new StudentGroupMembership(membershipId, studentId, groupId, semesterId,
                startDate.toLocalDate(), endDate == null ? null : endDate.toLocalDate(), active);
    }

    private static void requireStartDate(StudentGroupMembership membership) {
        if (membership.startDate() == null) {
            throw new IllegalArgumentException("startDate is required for student group membership");
        }
    }

    private static void setNullableDate(PreparedStatement p, int index, java.time.LocalDate value)
            throws SQLException {
        if (value == null) p.setNull(index, Types.DATE);
        else p.setDate(index, Date.valueOf(value));
    }
}
