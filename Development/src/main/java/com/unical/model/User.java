package com.unical.model;

import java.time.LocalDateTime;

/** Public user profile. Credential hashes deliberately live in AuthenticationCredentials instead. */
public abstract class User {
    private final Integer userId;
    private final String username;
    private final String fullName;
    private final String email;
    private final String phone;
    private final AccountStatus accountStatus;
    private final LocalDateTime createdAt;
    private final LocalDateTime lastLoginAt;

    protected User(Integer userId, String username, String fullName, String email, String phone,
                   AccountStatus accountStatus, LocalDateTime createdAt, LocalDateTime lastLoginAt) {
        this.userId = userId;
        this.username = username;
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.accountStatus = accountStatus;
        this.createdAt = createdAt;
        this.lastLoginAt = lastLoginAt;
    }

    public Integer userId() { return userId; }
    public String username() { return username; }
    public String fullName() { return fullName; }
    public String email() { return email; }
    public String phone() { return phone; }
    public AccountStatus accountStatus() { return accountStatus; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime lastLoginAt() { return lastLoginAt; }
    public abstract UserRole role();
    public abstract User withLastLoginAt(LocalDateTime value);
}
