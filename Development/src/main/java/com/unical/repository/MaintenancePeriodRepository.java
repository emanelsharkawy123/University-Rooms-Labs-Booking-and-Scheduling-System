package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.MaintenancePeriod;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists resource maintenance periods. */
public final class MaintenancePeriodRepository extends JdbcRepositorySupport {
    private static final String COLUMNS = "maintenanceId,resourceId,startDateTime,endDateTime,"
            + "description,createdByAdminId,createdAt";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM MaintenancePeriods ";

    public MaintenancePeriodRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<MaintenancePeriod> findById(int maintenanceId) {
        return find(SELECT + "WHERE maintenanceId=?", maintenanceId,
                MaintenancePeriodRepository::map);
    }

    public List<MaintenancePeriod> findByResourceId(int resourceId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(
                     SELECT + "WHERE resourceId=? ORDER BY startDateTime,maintenanceId")) {
            p.setInt(1, resourceId);
            try (ResultSet r = p.executeQuery()) {
                List<MaintenancePeriod> periods = new ArrayList<>();
                while (r.next()) periods.add(map(r));
                return List.copyOf(periods);
            }
        } catch (SQLException e) {
            throw failure("find maintenance periods by resource", e);
        }
    }

    public int insert(MaintenancePeriod maintenancePeriod) {
        Objects.requireNonNull(maintenancePeriod, "maintenancePeriod");
        return insert("INSERT INTO MaintenancePeriods "
                        + "(resourceId,startDateTime,endDateTime,description,createdByAdminId,createdAt) "
                        + "VALUES (?,?,?,?,?,?)",
                p -> {
                    p.setInt(1, maintenancePeriod.resourceId());
                    p.setObject(2, maintenancePeriod.startDateTime());
                    p.setObject(3, maintenancePeriod.endDateTime());
                    nullableString(p, 4, maintenancePeriod.description());
                    p.setInt(5, maintenancePeriod.createdByAdminId());
                    p.setObject(6, maintenancePeriod.createdAt());
                });
    }

    public void update(MaintenancePeriod maintenancePeriod) {
        Objects.requireNonNull(maintenancePeriod, "maintenancePeriod");
        if (maintenancePeriod.maintenanceId() == null) {
            throw new IllegalArgumentException("maintenanceId is required for update");
        }
        execute("update maintenance period", "UPDATE MaintenancePeriods SET resourceId=?,startDateTime=?,"
                        + "endDateTime=?,description=? WHERE maintenanceId=?",
                p -> {
                    p.setInt(1, maintenancePeriod.resourceId());
                    p.setObject(2, maintenancePeriod.startDateTime());
                    p.setObject(3, maintenancePeriod.endDateTime());
                    nullableString(p, 4, maintenancePeriod.description());
                    p.setInt(5, maintenancePeriod.maintenanceId());
                });
    }

    private static MaintenancePeriod map(ResultSet r) {
        try {
            return new MaintenancePeriod(r.getInt("maintenanceId"), r.getInt("resourceId"),
                    r.getObject("startDateTime", LocalDateTime.class),
                    r.getObject("endDateTime", LocalDateTime.class),
                    r.getString("description"), r.getInt("createdByAdminId"),
                    r.getObject("createdAt", LocalDateTime.class));
        } catch (SQLException e) {
            throw failure("map maintenance period", e);
        }
    }
}
