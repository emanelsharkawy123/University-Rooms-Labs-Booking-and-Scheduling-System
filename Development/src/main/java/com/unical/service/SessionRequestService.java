package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.AdditionalSessionRequest;
import com.unical.model.AssignmentStatus;
import com.unical.model.AllocationStatus;
import com.unical.model.AuditLog;
import com.unical.model.Admin;
import com.unical.model.ChangeScope;
import com.unical.model.DayOfWeek;
import com.unical.model.Doctor;
import com.unical.model.Instructor;
import com.unical.model.LabSupervisor;
import com.unical.model.OccurrenceStatus;
import com.unical.model.OccurrenceCancellationRequest;
import com.unical.model.ReplacementSessionRequest;
import com.unical.model.ResourceChangeRequest;
import com.unical.model.Resource;
import com.unical.model.ResourceAllocation;
import com.unical.model.MaintenancePeriod;
import com.unical.model.SchedulingConfiguration;
import com.unical.model.Session;
import com.unical.model.SessionModificationRequest;
import com.unical.model.SessionOccurrence;
import com.unical.model.SessionRequest;
import com.unical.model.SessionType;
import com.unical.model.TeachingAssignment;
import com.unical.model.TeachingAssignmentGroup;
import com.unical.model.StudentGroup;
import com.unical.model.User;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.MaintenancePeriodRepository;
import com.unical.repository.ResourceAllocationRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.SchedulingConfigurationRepository;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.SessionRepository;
import com.unical.repository.SessionRequestRepository;
import com.unical.repository.StudentGroupRepository;
import com.unical.repository.TeachingAssignmentRepository;
import com.unical.repository.TimetableRepository;
import com.unical.repository.ReplacementLinkRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Instructor submission and authorized retrieval for session requests. */
public final class SessionRequestService {
    private static final ZoneId EGYPT_ZONE = ZoneId.of("Africa/Cairo");
    private final SessionRequestRepository requests;
    private final TeachingAssignmentRepository assignments;
    private final SessionRepository sessions;
    private final SessionOccurrenceRepository occurrences;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final TimetableRepository timetables;
    private final ReplacementLinkRepository replacementLinks;
    private final ResourceRepository resources;
    private final StudentGroupRepository studentGroups;
    private final ResourceAllocationRepository resourceAllocations;
    private final MaintenancePeriodRepository maintenancePeriods;
    private final SchedulingConfigurationRepository schedulingConfigurations;
    private final AuditLogRepository auditLogs;
    private final ResourceChangeSubmissionValidator resourceChangeValidator;

    public SessionRequestService(SessionRequestRepository requests,
                                 TeachingAssignmentRepository assignments,
                                 SessionRepository sessions,
                                 SessionOccurrenceRepository occurrences,
                                 AuthorizationService authorization) {
        this.requests = Objects.requireNonNull(requests, "requests");
        this.assignments = Objects.requireNonNull(assignments, "assignments");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.occurrences = Objects.requireNonNull(occurrences, "occurrences");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = new JdbcTransactionManager(requests.databaseConfig());
        this.timetables = new TimetableRepository(requests.databaseConfig());
        this.replacementLinks = new ReplacementLinkRepository(requests.databaseConfig());
        this.resources = new ResourceRepository(requests.databaseConfig());
        this.studentGroups = new StudentGroupRepository(requests.databaseConfig());
        this.resourceAllocations = new ResourceAllocationRepository(requests.databaseConfig());
        this.maintenancePeriods = new MaintenancePeriodRepository(requests.databaseConfig());
        this.schedulingConfigurations = new SchedulingConfigurationRepository(requests.databaseConfig());
        this.auditLogs = new AuditLogRepository(requests.databaseConfig());
        this.resourceChangeValidator = new ResourceChangeSubmissionValidator();
    }

    /** Admins may view any session request; instructors receive only their own. */
    public Optional<SessionRequest> findById(int requestId) {
        User actor = authorization.requireOwnPermittedData();
        if (actor instanceof Admin) return requests.findById(requestId);
        Instructor instructor = asInstructor(actor);
        return requests.findById(requestId)
                .filter(request -> Objects.equals(request.submittedBy().userId(), instructor.userId()));
    }

    public List<SessionRequest> findSubmittedByCurrentInstructor() {
        Instructor instructor = requireInstructor();
        return requests.findBySubmittedByInstructorId(instructor.userId());
    }

    /** Returns owned cancelled occurrences blocked by an existing UC-28 replacement link or request. */
    public Set<Integer> findReplacementIneligibleOccurrenceIds(Collection<Integer> candidateOccurrenceIds) {
        Objects.requireNonNull(candidateOccurrenceIds, "candidateOccurrenceIds");
        Set<Integer> candidates = new HashSet<>();
        for (Integer occurrenceId : candidateOccurrenceIds) {
            if (occurrenceId == null || occurrenceId <= 0) {
                throw new IllegalArgumentException("Candidate occurrence IDs must be positive and non-null");
            }
            candidates.add(occurrenceId);
        }
        if (candidates.isEmpty()) return Set.of();
        return transactions.execute(() -> {
            Instructor instructor = requireInstructor();
            Set<Integer> blocked = new HashSet<>();
            for (Integer occurrenceId : candidates) {
                SessionOccurrence occurrence = occurrences.findById(occurrenceId)
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Occurrence " + occurrenceId + " does not exist"));
                Session session = sessions.findById(occurrence.sessionId())
                        .orElseThrow(() -> new IllegalStateException(
                                "Occurrence " + occurrenceId + " references a missing session"));
                TeachingAssignment assignment = findAssignmentForGroup(session.assignmentGroupId());
                boolean roleOwnsAssignment=instructor instanceof Doctor&&assignment.sessionType()==SessionType.Lecture
                        ||instructor instanceof LabSupervisor&&assignment.sessionType()==SessionType.Practical;
                if (!roleOwnsAssignment||assignment.instructorId()!=instructor.userId()
                        ||occurrence.status()!=OccurrenceStatus.Cancelled) blocked.add(occurrenceId);
            }
            requests.findByType(com.unical.model.SessionRequestType.ReplacementSession).stream()
                    .filter(ReplacementSessionRequest.class::isInstance)
                    .map(ReplacementSessionRequest.class::cast)
                    .map(ReplacementSessionRequest::originalOccurrenceId)
                    .filter(candidates::contains).forEach(blocked::add);
            replacementLinks.findAll().stream().map(com.unical.model.ReplacementLink::originalOccurrenceId)
                    .filter(candidates::contains).forEach(blocked::add);
            return Set.copyOf(blocked);
        });
    }

    public int submitAdditionalSession(int assignmentGroupId, LocalDate proposedDate,
                                       LocalTime proposedStartTime, String reason) {
        return submitAdditionalSession(assignmentGroupId, proposedDate, proposedStartTime, null, reason);
    }

    public int submitAdditionalSession(int assignmentGroupId, LocalDate proposedDate,
                                       LocalTime proposedStartTime, Integer proposedResourceId,
                                       String reason) {
        if (proposedResourceId == null || proposedResourceId <= 0) {
            throw new IllegalArgumentException("Select an eligible resource before submitting an Additional Session");
        }
        return transactions.execute(() -> {
            Instructor instructor = requireInstructor();
            TeachingAssignment assignment = findAssignmentForGroup(assignmentGroupId);
            requireAssignmentOwner(assignment, instructor);
            AdditionalSessionRequest request = new AdditionalSessionRequest(null, instructor,
                    LocalDateTime.now(EGYPT_ZONE), reason, assignmentGroupId, proposedDate,
                    proposedStartTime, proposedResourceId);
            return requests.insert(request);
        });
    }

    public int submitSessionModification(ChangeScope changeScope, LocalDate effectiveFromDate,
                                         LocalDate proposedDate, DayOfWeek proposedDayOfWeek,
                                         LocalTime proposedStartTime, Integer sessionId,
                                         Integer occurrenceId, String reason) {
        return transactions.execute(() -> {
            Instructor instructor = requireTargetOwner(sessionId, occurrenceId);
            SessionModificationRequest request = new SessionModificationRequest(null, instructor,
                    LocalDateTime.now(), reason, changeScope, effectiveFromDate, proposedDate,
                    proposedDayOfWeek, proposedStartTime, sessionId, occurrenceId);
            return requests.insert(request);
        });
    }

    /**
     * Legacy unscoped submission retained for source compatibility only. New callers must use
     * the target-aware scoped overload.
     */
    @Deprecated
    public int submitResourceChange(Integer proposedResourceId, String reason) {
        return transactions.execute(() -> {
            Instructor instructor = requireInstructor();
            ResourceChangeRequest request = new ResourceChangeRequest(null, instructor,
                    LocalDateTime.now(), reason, proposedResourceId);
            return requests.insert(request);
        });
    }

    /** Submits a resource change for one occurrence; OneOccurrence is the default scope. */
    public int submitResourceChange(int sessionId, int occurrenceId,
                                    int proposedResourceId, String reason) {
        return submitResourceChange(sessionId, occurrenceId, proposedResourceId,
                ChangeScope.OneOccurrence, null, List.of(), reason);
    }

    /** Submits a scoped resource change after ownership and initial scheduling validation. */
    public int submitResourceChange(int sessionId, Integer occurrenceId,
                                    int proposedResourceId, ChangeScope scope,
                                    LocalDate effectiveFromDate,
                                    Collection<Integer> selectedOccurrenceIds,
                                    String reason) {
        return transactions.execute(() -> {
            LocalDateTime submittedAt = LocalDateTime.now(EGYPT_ZONE);
            LocalDate today = submittedAt.toLocalDate();
            List<Integer> selection = validatedSelection(scope, selectedOccurrenceIds);
            Instructor instructor = requireInstructor();
            if (sessionId <= 0) {
                throw new IllegalArgumentException("A positive target session ID is required");
            }
            if (proposedResourceId <= 0) {
                throw new IllegalArgumentException("A positive proposed resource ID is required");
            }

            Session session = sessions.findById(sessionId)
                    .orElseThrow(() -> new IllegalArgumentException("Session " + sessionId + " does not exist"));
            TeachingAssignment assignment = findAssignmentForGroup(session.assignmentGroupId());
            requireAssignmentOwner(assignment, instructor);

            List<SessionOccurrence> sessionOccurrences = occurrences.findBySessionId(sessionId);
            List<SessionOccurrence> affectedOccurrences = resourceChangeValidator.resolveOccurrences(
                    scope, sessionId, occurrenceId, effectiveFromDate, selection,
                    sessionOccurrences, today);

            Integer groupId = assignment.groups().stream()
                    .filter(group -> Objects.equals(group.assignmentGroupId(), session.assignmentGroupId()))
                    .map(TeachingAssignmentGroup::groupId)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "The Session assignment group is not linked to its approved assignment"));
            StudentGroup group = studentGroups.findById(groupId)
                    .orElseThrow(() -> new IllegalStateException("Student group " + groupId + " does not exist"));
            Resource resource = resources.findById(proposedResourceId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Resource " + proposedResourceId + " does not exist"));
            SchedulingConfiguration configuration = schedulingConfigurations.findActive()
                    .orElseThrow(() -> new IllegalStateException(
                            "An active scheduling configuration is required for initial validation"));
            List<MaintenancePeriod> resourceMaintenance = maintenancePeriods.findByResourceId(proposedResourceId);
            List<ResourceAllocation> resourceAllocationsForResource =
                    resourceAllocations.findByResourceId(proposedResourceId);
            Set<Integer> affectedIds = affectedOccurrences.stream()
                    .map(SessionOccurrence::occurrenceId).collect(Collectors.toSet());
            Map<Integer, SessionOccurrence> allocationOccurrences = resourceAllocationsForResource.stream()
                    .filter(allocation -> allocation.status() == AllocationStatus.Active)
                    .filter(allocation -> !affectedIds.contains(allocation.occurrenceId()))
                    .map(ResourceAllocation::occurrenceId).distinct()
                    .map(id -> occurrences.findById(id).orElseThrow(() -> new IllegalStateException(
                            "An active resource allocation references missing occurrence " + id)))
                    .collect(Collectors.toMap(SessionOccurrence::occurrenceId, value -> value));
            resourceChangeValidator.validateResource(assignment, group, resource,
                    affectedOccurrences, resourceMaintenance, resourceAllocationsForResource,
                    allocationOccurrences, configuration);

            ResourceChangeRequest request = new ResourceChangeRequest(null, instructor,
                    submittedAt, reason, sessionId, occurrenceId, proposedResourceId,
                    scope, effectiveFromDate, selection);
            int requestId = requests.insert(request);
            auditLogs.insert(new AuditLog(null, instructor.userId(), "SubmitResourceChangeRequest",
                    "Request", requestId, null,
                    resourceChangeAuditValues(request, affectedOccurrences), submittedAt));
            return requestId;
        });
    }

    private static List<Integer> validatedSelection(ChangeScope scope,
                                                    Collection<Integer> occurrenceIds) {
        Objects.requireNonNull(occurrenceIds, "selectedOccurrenceIds");
        List<Integer> copy = new ArrayList<>(occurrenceIds.size());
        Set<Integer> seen = new HashSet<>();
        for (Integer occurrenceId : occurrenceIds) {
            if (occurrenceId == null || occurrenceId <= 0) {
                throw new IllegalArgumentException("Selected occurrence IDs must be positive and non-null");
            }
            if (!seen.add(occurrenceId)) {
                throw new IllegalArgumentException("Selected occurrence IDs must not contain duplicates");
            }
            copy.add(occurrenceId);
        }
        if (scope != ChangeScope.SelectedOccurrences && !copy.isEmpty()) {
            throw new IllegalArgumentException("Only SelectedOccurrences may supply selected occurrence IDs");
        }
        if (scope == ChangeScope.SelectedOccurrences && copy.isEmpty()) {
            throw new IllegalArgumentException("SelectedOccurrences requires at least one occurrence ID");
        }
        return List.copyOf(copy);
    }

    private static String resourceChangeAuditValues(ResourceChangeRequest request,
                                                    List<SessionOccurrence> affectedOccurrences) {
        StringBuilder occurrenceIds = new StringBuilder("[");
        for (int i = 0; i < affectedOccurrences.size(); i++) {
            if (i > 0) occurrenceIds.append(',');
            occurrenceIds.append(affectedOccurrences.get(i).occurrenceId());
        }
        occurrenceIds.append(']');
        String effectiveDate = request.effectiveFromDate() == null
                ? "null" : "\"" + request.effectiveFromDate() + "\"";
        return "{\"requestType\":\"ResourceChange\",\"sessionId\":"
                + request.sessionId() + ",\"scope\":\"" + request.changeScope().name()
                + "\",\"effectiveFromDate\":" + effectiveDate
                + ",\"proposedResourceId\":" + request.proposedResourceId()
                + ",\"affectedOccurrenceIds\":" + occurrenceIds + "}";
    }

    public int submitOccurrenceCancellation(Integer sessionId, Integer occurrenceId,
                                            String reason) {
        return transactions.execute(() -> {
            Instructor instructor = requireTargetOwner(sessionId, occurrenceId);
            OccurrenceCancellationRequest request = new OccurrenceCancellationRequest(null,
                    instructor, LocalDateTime.now(), reason, sessionId, occurrenceId);
            return requests.insert(request);
        });
    }

    public int submitReplacement(LocalDate proposedDate, LocalTime proposedStartTime,
                                 int originalOccurrenceId, String reason) {
        return submitReplacement(proposedDate, proposedStartTime, null,
                originalOccurrenceId, reason);
    }

    /** Submits a Replacement request carrying its explicitly selected proposed resource. */
    public int submitReplacement(LocalDate proposedDate, LocalTime proposedStartTime,
                                 Integer proposedResourceId, int originalOccurrenceId,
                                 String reason) {
        if (proposedResourceId != null && proposedResourceId <= 0) {
            throw new IllegalArgumentException("proposedResourceId must be positive when supplied");
        }
        return transactions.execute(() -> {
            Instructor instructor = requireInstructor();
            SessionOccurrence original = occurrences.findById(originalOccurrenceId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Occurrence " + originalOccurrenceId + " does not exist"));
            if (original.status() != OccurrenceStatus.Cancelled) {
                throw new IllegalStateException("A replacement may be requested only for a cancelled occurrence");
            }
            if (replacementLinks.findByOriginalOccurrenceId(originalOccurrenceId).isPresent()) {
                throw new IllegalStateException("A replacement session already exists for this occurrence");
            }
            Session originalSession = sessions.findById(original.sessionId())
                    .orElseThrow(() -> new IllegalStateException("The original session no longer exists"));
            var semester = timetables.findById(originalSession.timetableId())
                    .orElseThrow(() -> new IllegalStateException("The original timetable no longer exists"))
                    .semester();
            if (proposedDate == null || proposedDate.isBefore(semester.startDate())
                    || proposedDate.isAfter(semester.endDate())) {
                throw new IllegalArgumentException("The proposed replacement date must be within the original semester");
            }
            if (proposedResourceId != null && resources.findById(proposedResourceId).isEmpty()) {
                throw new IllegalArgumentException("Proposed resource " + proposedResourceId + " does not exist");
            }
            Instructor owner = requireOwnerOfSession(original.sessionId());
            requireSameInstructor(owner, instructor);
            ReplacementSessionRequest request = new ReplacementSessionRequest(null, instructor,
                    LocalDateTime.now(EGYPT_ZONE), reason, proposedDate, proposedStartTime,
                    originalOccurrenceId, proposedResourceId);
            return requests.insert(request);
        });
    }

    private Instructor requireTargetOwner(Integer sessionId, Integer occurrenceId) {
        Instructor instructor = requireInstructor();
        if (occurrenceId != null && sessionId == null) {
            throw new IllegalArgumentException("occurrenceId requires sessionId");
        }
        if (sessionId != null) {
            Instructor owner = requireOwnerOfSession(sessionId);
            requireSameInstructor(owner, instructor);
        }
        if (occurrenceId != null) {
            SessionOccurrence occurrence = occurrences.findById(occurrenceId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Occurrence " + occurrenceId + " does not exist"));
            if (!occurrence.sessionId().equals(sessionId)) {
                throw new IllegalArgumentException("Occurrence does not belong to the supplied session");
            }
        }
        return instructor;
    }

    private Instructor requireOwnerOfSession(int sessionId) {
        Session session = sessions.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Session " + sessionId + " does not exist"));
        TeachingAssignment assignment = findAssignmentForGroup(session.assignmentGroupId());
        return requireOwner(assignment);
    }

    private TeachingAssignment findAssignmentForGroup(int assignmentGroupId) {
        TeachingAssignment found = null;
        for (TeachingAssignment assignment : assignments.findAll()) {
            for (TeachingAssignmentGroup group : assignment.groups()) {
                if (group.assignmentGroupId() != null
                        && group.assignmentGroupId() == assignmentGroupId) {
                    if (found != null) {
                        throw new IllegalStateException("Multiple teaching assignments contain group link "
                                + assignmentGroupId);
                    }
                    found = assignment;
                }
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("Assignment group " + assignmentGroupId + " does not exist");
        }
        if (found.status() != AssignmentStatus.Approved) {
            throw new IllegalStateException("Only an approved teaching assignment may be used for a request");
        }
        return found;
    }

    private Instructor requireOwner(TeachingAssignment assignment) {
        Instructor actor = requireInstructorFor(assignment.sessionType());
        if (assignment.instructorId() != actor.userId()) {
            throw new SecurityException("The teaching assignment does not belong to the signed-in instructor");
        }
        return actor;
    }

    private void requireAssignmentOwner(TeachingAssignment assignment, Instructor instructor) {
        requireSameInstructor(requireOwner(assignment), instructor);
    }

    private static void requireSameInstructor(Instructor owner, Instructor instructor) {
        if (!Objects.equals(owner.userId(), instructor.userId())) {
            throw new SecurityException("The target does not belong to the signed-in instructor");
        }
    }

    private Instructor requireInstructorFor(SessionType sessionType) {
        User actor = switch (sessionType) {
            case Lecture -> authorization.requireDoctorForLectureRequestSubmission();
            case Practical -> authorization.requireLabSupervisorForPracticalRequestSubmission();
        };
        return asInstructor(actor);
    }

    private Instructor requireInstructor() {
        return asInstructor(authorization.requireOwnPermittedData());
    }

    private static Instructor asInstructor(User actor) {
        if (!(actor instanceof Doctor) && !(actor instanceof LabSupervisor)) {
            throw new SecurityException("Only Doctors and Lab Supervisors may submit session requests");
        }
        if (actor.userId() == null) {
            throw new IllegalStateException("The signed-in instructor has no persisted user ID");
        }
        return (Instructor) actor;
    }
}
