package com.unical.model;
import java.time.LocalDateTime;
public final class Admin extends User {
    public Admin(Integer id,String username,String fullName,String email,String phone,AccountStatus status,LocalDateTime createdAt,LocalDateTime lastLoginAt) { super(id,username,fullName,email,phone,status,createdAt,lastLoginAt); }
    @Override public UserRole role() { return UserRole.ADMIN; }
    @Override public Admin withLastLoginAt(LocalDateTime value) { return new Admin(userId(),username(),fullName(),email(),phone(),accountStatus(),createdAt(),value); }
}
