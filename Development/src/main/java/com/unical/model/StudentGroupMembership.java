package com.unical.model;

import java.time.LocalDate;

public record StudentGroupMembership(Integer membershipId, int studentId, int groupId, int semesterId,
                                     LocalDate startDate, LocalDate endDate, boolean active) { }
