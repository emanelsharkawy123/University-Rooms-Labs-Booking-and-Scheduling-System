package com.unical.model;

import java.time.LocalDateTime;

public abstract class Instructor extends User {
    protected Instructor(Integer userId, String username, String fullName, String email, String phone,
                         AccountStatus accountStatus, LocalDateTime createdAt, LocalDateTime lastLoginAt) {
        super(userId, username, fullName, email, phone, accountStatus, createdAt, lastLoginAt);
    }
}
