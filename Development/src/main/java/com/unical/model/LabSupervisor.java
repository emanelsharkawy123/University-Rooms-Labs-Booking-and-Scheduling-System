package com.unical.model;
import java.time.LocalDateTime;
public final class LabSupervisor extends Instructor {
    public LabSupervisor(Integer id,String username,String fullName,String email,String phone,AccountStatus status,LocalDateTime createdAt,LocalDateTime lastLoginAt) { super(id,username,fullName,email,phone,status,createdAt,lastLoginAt); }
    @Override public UserRole role() { return UserRole.LAB_SUPERVISOR; }
    @Override public LabSupervisor withLastLoginAt(LocalDateTime value) { return new LabSupervisor(userId(),username(),fullName(),email(),phone(),accountStatus(),createdAt(),value); }
}
