package com.unical.model;

public record StudentGroup(Integer groupId, String groupName, int expectedStudentCount,
                           int departmentId, int academicLevelId, boolean active) { }
