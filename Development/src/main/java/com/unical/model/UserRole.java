package com.unical.model;

/** Exact discriminator values accepted by Users.userType. */
public enum UserRole {
    ADMIN("Admin"), DOCTOR("Doctor"), LAB_SUPERVISOR("LabSupervisor"), STUDENT("Student");

    private final String databaseValue;
    UserRole(String databaseValue) { this.databaseValue = databaseValue; }
    public String databaseValue() { return databaseValue; }
    public static UserRole fromDatabase(String value) {
        for (UserRole role : values()) if (role.databaseValue.equals(value)) return role;
        throw new IllegalArgumentException("Unknown user role from database: " + value);
    }
}
