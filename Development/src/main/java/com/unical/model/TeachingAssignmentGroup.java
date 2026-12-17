package com.unical.model;

import java.time.LocalDateTime;

public record TeachingAssignmentGroup(Integer assignmentGroupId, int assignmentId, int groupId,
                                      LocalDateTime assignedAt) { }
