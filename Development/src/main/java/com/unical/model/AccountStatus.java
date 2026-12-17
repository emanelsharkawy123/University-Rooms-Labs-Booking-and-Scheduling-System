package com.unical.model;

/** Values accepted by Users.accountStatus. */
public enum AccountStatus {
    ACTIVE("Active"), INACTIVE("Inactive");

    private final String databaseValue;
    AccountStatus(String databaseValue) { this.databaseValue = databaseValue; }
    public String databaseValue() { return databaseValue; }
    public static AccountStatus fromDatabase(String value) {
        for (AccountStatus status : values()) if (status.databaseValue.equals(value)) return status;
        throw new IllegalArgumentException("Unknown account status from database: " + value);
    }
}
