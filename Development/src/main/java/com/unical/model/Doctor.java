package com.unical.model;
import java.time.LocalDateTime;
public final class Doctor extends Instructor {
    public Doctor(Integer id,String username,String fullName,String email,String phone,AccountStatus status,LocalDateTime createdAt,LocalDateTime lastLoginAt) { super(id,username,fullName,email,phone,status,createdAt,lastLoginAt); }
    @Override public UserRole role() { return UserRole.DOCTOR; }
    @Override public Doctor withLastLoginAt(LocalDateTime value) { return new Doctor(userId(),username(),fullName(),email(),phone(),accountStatus(),createdAt(),value); }
}
