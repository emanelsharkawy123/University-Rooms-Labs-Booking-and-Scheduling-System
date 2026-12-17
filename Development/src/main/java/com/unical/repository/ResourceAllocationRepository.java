package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.AllocationStatus;
import com.unical.model.ResourceAllocation;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists current and historical resource allocations. */
public final class ResourceAllocationRepository extends JdbcRepositorySupport {
    private static final String COLUMNS =
            "allocationId,occurrenceId,resourceId,allocatedAt,releasedAt,status";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM ResourceAllocations ";

    public ResourceAllocationRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<ResourceAllocation> findById(int allocationId) {
        return find(SELECT + "WHERE allocationId=?", allocationId,
                ResourceAllocationRepository::map);
    }

    public List<ResourceAllocation> findByOccurrenceId(int occurrenceId) {
        return queryById("find allocations by occurrence",
                SELECT + "WHERE occurrenceId=? ORDER BY allocatedAt,allocationId", occurrenceId);
    }

    public Optional<ResourceAllocation> findActiveByOccurrenceId(int occurrenceId) {
        String sql = SELECT + "WHERE occurrenceId=? AND status=? ORDER BY allocatedAt,allocationId";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, occurrenceId);
            p.setString(2, AllocationStatus.Active.name());
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return Optional.empty();
                ResourceAllocation allocation = map(r);
                if (r.next()) {
                    throw new SQLException("Multiple Active allocations exist for occurrence " + occurrenceId);
                }
                return Optional.of(allocation);
            }
        } catch (SQLException e) {
            throw failure("find active allocation by occurrence", e);
        }
    }

    public List<ResourceAllocation> findByResourceId(int resourceId) {
        return queryById("find allocations by resource",
                SELECT + "WHERE resourceId=? ORDER BY allocatedAt,allocationId", resourceId);
    }

    public int insert(ResourceAllocation allocation) {
        Objects.requireNonNull(allocation, "allocation");
        return insert("INSERT INTO ResourceAllocations "
                        + "(occurrenceId,resourceId,allocatedAt,releasedAt,status) VALUES (?,?,?,?,?)",
                p -> {
                    p.setInt(1, allocation.occurrenceId());
                    p.setInt(2, allocation.resourceId());
                    p.setObject(3, allocation.allocatedAt());
                    if (allocation.releasedAt() == null) {
                        p.setNull(4, java.sql.Types.TIMESTAMP);
                    } else {
                        p.setObject(4, allocation.releasedAt());
                    }
                    p.setString(5, allocation.status().name());
                });
    }

    public void release(int allocationId, LocalDateTime releasedAt) {
        Objects.requireNonNull(releasedAt, "releasedAt");
        String sql = "UPDATE ResourceAllocations SET status=?,releasedAt=? "
                + "WHERE allocationId=? AND status=?";
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, AllocationStatus.Released.name());
            p.setObject(2, releasedAt);
            p.setInt(3, allocationId);
            p.setString(4, AllocationStatus.Active.name());
            if (p.executeUpdate() != 1) {
                throw new SQLException("Allocation " + allocationId
                        + " does not exist or is not Active");
            }
        } catch (SQLException e) {
            throw failure("release allocation", e);
        }
    }

    private List<ResourceAllocation> queryById(String operation, String sql, int id) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, id);
            try (ResultSet r = p.executeQuery()) {
                List<ResourceAllocation> allocations = new ArrayList<>();
                while (r.next()) allocations.add(map(r));
                return List.copyOf(allocations);
            }
        } catch (SQLException e) {
            throw failure(operation, e);
        }
    }

    private static ResourceAllocation map(ResultSet r) {
        try {
            String statusValue = r.getString("status");
            AllocationStatus status;
            try {
                status = AllocationStatus.valueOf(statusValue);
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new SQLException("Unexpected ResourceAllocations.status value: " + statusValue, e);
            }
            return new ResourceAllocation(r.getInt("allocationId"), r.getInt("occurrenceId"),
                    r.getInt("resourceId"), r.getObject("allocatedAt", LocalDateTime.class),
                    r.getObject("releasedAt", LocalDateTime.class), status);
        } catch (SQLException e) {
            throw failure("map resource allocation", e);
        }
    }
}
