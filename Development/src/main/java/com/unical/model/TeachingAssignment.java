package com.unical.model;

import java.time.LocalDateTime;
import java.util.List;

/** Assignment status is persisted as defined by the schema; associated groups are many-to-many. */
public record TeachingAssignment(Integer assignmentId, int instructorId, int courseId, int academicLevelId,
                                 int semesterId, SessionType sessionType, AssignmentStatus status,
                                 LocalDateTime submittedAt,
                                 Integer reviewedByAdminId, LocalDateTime reviewedAt, String decisionNotes,
                                 List<TeachingAssignmentGroup> groups) {
    public TeachingAssignment {
        groups = groups == null ? List.of() : List.copyOf(groups);
    }
}
