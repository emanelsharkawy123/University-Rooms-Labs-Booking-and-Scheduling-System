package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.Admin;
import com.unical.model.AuditLog;
import com.unical.model.Resource;
import com.unical.model.ResourceAvailability;
import com.unical.model.Equipment;
import com.unical.model.User;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.EquipmentRepository;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Admin-only resource inventory and availability operations. */
public final class ResourceManagementService {
    private static final ZoneId EGYPT_ZONE = ZoneId.of("Africa/Cairo");
    private final ResourceRepository resources;
    private final AuditLogRepository auditLogs;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final EquipmentRepository equipment;

    public ResourceManagementService(ResourceRepository resources, AuditLogRepository auditLogs,
                                     AuthorizationService authorization) {
        this(resources, auditLogs, authorization, new JdbcTransactionManager(resources.databaseConfig()));
    }

    public ResourceManagementService(ResourceRepository resources, AuditLogRepository auditLogs,
                                     AuthorizationService authorization, JdbcTransactionManager transactions) {
        this.resources = Objects.requireNonNull(resources, "resources");
        this.auditLogs = Objects.requireNonNull(auditLogs, "auditLogs");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.equipment = new EquipmentRepository(resources.databaseConfig());
    }

    public List<Resource> findAll() {
        requireAdmin();
        return resources.findAll();
    }

    public Optional<Resource> findById(int resourceId) {
        requireAdmin();
        return resources.findById(resourceId);
    }

    /** Equipment is managed by an Admin and remains attached to its resource record. */
    public List<Equipment> findEquipment(int resourceId) {
        requireAdmin();
        resources.findById(resourceId).orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
        return equipment.findByResourceId(resourceId);
    }

    public int addEquipment(Equipment item) {
        Admin admin = requireAdmin();
        Objects.requireNonNull(item, "equipment");
        if (item.equipmentId() != null) throw new IllegalArgumentException("equipmentId must be null for insert");
        validateEquipment(item);
        return transactions.execute(() -> {
            resources.findById(item.resourceId()).orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
            int id = equipment.insert(item);
            auditLogs.insert(new AuditLog(null, admin.userId(), "AddResourceEquipment", "Equipment", id,
                    null, item.toString(), LocalDateTime.now(EGYPT_ZONE)));
            return id;
        });
    }

    public void updateEquipment(Equipment item) {
        Admin admin = requireAdmin();
        Objects.requireNonNull(item, "equipment");
        if (item.equipmentId() == null) throw new IllegalArgumentException("equipmentId is required for update");
        validateEquipment(item);
        transactions.execute(() -> {
            Equipment previous = equipment.findById(item.equipmentId())
                    .orElseThrow(() -> new IllegalArgumentException("Equipment does not exist"));
            resources.findById(item.resourceId()).orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
            equipment.update(item);
            auditLogs.insert(new AuditLog(null, admin.userId(), "UpdateResourceEquipment", "Equipment",
                    item.equipmentId(), previous.toString(), item.toString(), LocalDateTime.now(EGYPT_ZONE)));
            return null;
        });
    }

    public int create(Resource resource) {
        Admin admin = requireAdmin();
        validate(resource);
        if (resource.resourceId() != null) throw new IllegalArgumentException("resourceId must be null for insert");
        return transactions.execute(() -> {
            int id = resources.insert(resource);
            auditLogs.insert(new AuditLog(null, admin.userId(), "CreateResource", "Resource", id, null,
                    resource.toString(), LocalDateTime.now(EGYPT_ZONE)));
            return id;
        });
    }

    public void update(Resource resource) {
        Admin admin = requireAdmin();
        validate(resource);
        if (resource.resourceId() == null) throw new IllegalArgumentException("resourceId is required for update");
        transactions.execute(() -> {
            Resource old = resources.findById(resource.resourceId())
                    .orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
            resources.update(resource);
            auditLogs.insert(new AuditLog(null, admin.userId(), "UpdateResource", "Resource",
                    resource.resourceId(), old.toString(), resource.toString(), LocalDateTime.now(EGYPT_ZONE)));
            return null;
        });
    }

    /** Deactivation preserves historical allocations; no hard-delete operation is exposed. */
    public void deactivate(int resourceId) {
        Admin admin = requireAdmin();
        transactions.execute(() -> {
            Resource old = resources.findById(resourceId)
                    .orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
            if (!old.active()) return null;
            Resource inactive = new Resource(old.resourceId(), old.resourceName(), old.resourceCode(),
                    old.resourceType(), old.location(), old.capacity(), old.availabilityStatus(), false);
            resources.update(inactive);
            auditLogs.insert(new AuditLog(null, admin.userId(), "DeactivateResource", "Resource", resourceId,
                    old.toString(), inactive.toString(), LocalDateTime.now(EGYPT_ZONE)));
            return null;
        });
    }

    public void updateAvailability(int resourceId, ResourceAvailability availability) {
        Admin admin = requireAdmin();
        Objects.requireNonNull(availability, "availability");
        transactions.execute(() -> {
            Resource old = resources.findById(resourceId)
                    .orElseThrow(() -> new IllegalArgumentException("Resource does not exist"));
            Resource changed = new Resource(old.resourceId(), old.resourceName(), old.resourceCode(),
                    old.resourceType(), old.location(), old.capacity(), availability, old.active());
            resources.update(changed);
            auditLogs.insert(new AuditLog(null, admin.userId(), "UpdateResourceAvailability", "Resource",
                    resourceId, old.availabilityStatus().name(), availability.name(), LocalDateTime.now(EGYPT_ZONE)));
            return null;
        });
    }

    private Admin requireAdmin() {
        User actor = authorization.requireAdminForUserManagement();
        if (!(actor instanceof Admin admin)) throw new SecurityException("An Admin account is required");
        return admin;
    }

    private static void validate(Resource resource) {
        Objects.requireNonNull(resource, "resource");
        if (resource.resourceName() == null || resource.resourceName().isBlank()
                || resource.resourceCode() == null || resource.resourceCode().isBlank()
                || resource.resourceType() == null || resource.availabilityStatus() == null
                || resource.capacity() <= 0) {
            throw new IllegalArgumentException("Resource name, code, type, availability, and positive capacity are required");
        }
    }

    private static void validateEquipment(Equipment item) {
        if (item.resourceId() <= 0 || item.equipmentName().isBlank() || item.quantity() <= 0) {
            throw new IllegalArgumentException("Equipment requires a resource, name, and positive quantity");
        }
    }
}
