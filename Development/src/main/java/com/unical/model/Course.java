package com.unical.model;

public record Course(Integer courseId, String courseCode, String courseName, String description,
                     int departmentId, boolean active) { }
