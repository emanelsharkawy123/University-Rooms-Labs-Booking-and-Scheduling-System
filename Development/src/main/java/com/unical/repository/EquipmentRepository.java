package com.unical.repository;

import com.unical.config.DatabaseConfig;
import com.unical.config.JdbcConnectionFactory;
import com.unical.model.Equipment;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Persists equipment descriptions associated with resources. */
public final class EquipmentRepository extends JdbcRepositorySupport {
    private static final String COLUMNS =
            "equipmentId,resourceId,equipmentName,description,quantity";
    private static final String SELECT = "SELECT " + COLUMNS + " FROM Equipment ";

    public EquipmentRepository(DatabaseConfig config) {
        super(config);
    }

    public Optional<Equipment> findById(int equipmentId) {
        return find(SELECT + "WHERE equipmentId=?", equipmentId, EquipmentRepository::map);
    }

    public List<Equipment> findByResourceId(int resourceId) {
        try (Connection c = JdbcConnectionFactory.openConnection(config);
             PreparedStatement p = c.prepareStatement(
                     SELECT + "WHERE resourceId=? ORDER BY equipmentId")) {
            p.setInt(1, resourceId);
            try (ResultSet r = p.executeQuery()) {
                List<Equipment> equipment = new ArrayList<>();
                while (r.next()) equipment.add(map(r));
                return List.copyOf(equipment);
            }
        } catch (SQLException e) {
            throw failure("find equipment by resource", e);
        }
    }

    public int insert(Equipment equipment) {
        requireValid(equipment);
        return insert("INSERT INTO Equipment (resourceId,equipmentName,description,quantity) "
                        + "VALUES (?,?,?,?)",
                p -> {
                    p.setInt(1, equipment.resourceId());
                    p.setString(2, equipment.equipmentName());
                    nullableString(p, 3, equipment.description());
                    p.setInt(4, equipment.quantity());
                });
    }

    public void update(Equipment equipment) {
        requireValid(equipment);
        if (equipment.equipmentId() == null) {
            throw new IllegalArgumentException("equipmentId is required for update");
        }
        execute("update equipment",
                "UPDATE Equipment SET resourceId=?,equipmentName=?,description=?,quantity=? "
                        + "WHERE equipmentId=?",
                p -> {
                    p.setInt(1, equipment.resourceId());
                    p.setString(2, equipment.equipmentName());
                    nullableString(p, 3, equipment.description());
                    p.setInt(4, equipment.quantity());
                    p.setInt(5, equipment.equipmentId());
                });
    }

    private static Equipment map(ResultSet r) {
        try {
            return new Equipment(r.getInt("equipmentId"), r.getInt("resourceId"),
                    r.getString("equipmentName"), r.getString("description"),
                    r.getInt("quantity"));
        } catch (SQLException e) {
            throw failure("map equipment", e);
        }
    }

    private static void requireValid(Equipment equipment) {
        Objects.requireNonNull(equipment, "equipment");
        Objects.requireNonNull(equipment.resourceId(), "resourceId");
        Objects.requireNonNull(equipment.equipmentName(), "equipmentName");
        if (equipment.equipmentName().isBlank()) {
            throw new IllegalArgumentException("equipmentName must not be blank");
        }
        if (equipment.quantity() <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
