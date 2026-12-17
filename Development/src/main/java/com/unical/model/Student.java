package com.unical.model;
import java.time.LocalDateTime;
public final class Student extends User {
    public Student(Integer id,String username,String fullName,String email,String phone,AccountStatus status,LocalDateTime createdAt,LocalDateTime lastLoginAt) { super(id,username,fullName,email,phone,status,createdAt,lastLoginAt); }
    @Override public UserRole role() { return UserRole.STUDENT; }
    @Override public Student withLastLoginAt(LocalDateTime value) { return new Student(userId(),username(),fullName(),email(),phone(),accountStatus(),createdAt(),value); }
}
