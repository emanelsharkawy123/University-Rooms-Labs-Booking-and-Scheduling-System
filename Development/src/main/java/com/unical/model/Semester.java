package com.unical.model;

import java.time.LocalDate;

public record Semester(Integer semesterId, String semesterName, LocalDate startDate, LocalDate endDate, boolean active) { }
