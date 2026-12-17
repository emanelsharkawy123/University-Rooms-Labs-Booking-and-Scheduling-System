package com.unical.service;

import com.unical.config.JdbcTransactionManager;
import com.unical.model.Admin;
import com.unical.model.AuditLog;
import com.unical.model.AvailabilityChangeRequest;
import com.unical.model.Doctor;
import com.unical.model.Instructor;
import com.unical.model.LabSupervisor;
import com.unical.model.RequestStatusHistory;
import com.unical.model.RequestValidationRecord;
import com.unical.model.Notification;
import com.unical.model.Request;
import com.unical.model.RequestStatus;
import com.unical.model.Resource;
import com.unical.model.ResourceAllocation;
import com.unical.model.ResourceChangeRequest;
import com.unical.model.ReplacementSessionRequest;
import com.unical.model.Session;
import com.unical.model.SessionOccurrence;
import com.unical.model.SessionModificationRequest;
import com.unical.model.OccurrenceCancellationRequest;
import com.unical.model.SessionChangeHistory;
import com.unical.model.SessionRequest;
import com.unical.model.SessionRequestType;
import com.unical.model.StudentGroup;
import com.unical.model.TeachingAssignment;
import com.unical.model.TeachingAssignmentGroup;
import com.unical.model.WeeklyAvailability;
import com.unical.model.User;
import com.unical.repository.AvailabilityChangeRequestRepository;
import com.unical.repository.AuditLogRepository;
import com.unical.repository.NotificationRepository;
import com.unical.repository.RequestWorkflowRepository;
import com.unical.repository.SessionRequestRepository;
import com.unical.repository.SessionOccurrenceRepository;
import com.unical.repository.MaintenancePeriodRepository;
import com.unical.repository.OccurrenceInstructorAssignmentRepository;
import com.unical.repository.ResourceAllocationRepository;
import com.unical.repository.ResourceRepository;
import com.unical.repository.ReplacementLinkRepository;
import com.unical.repository.SchedulingConfigurationRepository;
import com.unical.repository.SessionRepository;
import com.unical.repository.StudentGroupRepository;
import com.unical.repository.StudentGroupMembershipRepository;
import com.unical.repository.TeachingAssignmentRepository;
import com.unical.repository.TimetableRepository;
import com.unical.repository.WeeklyAvailabilityRepository;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.List;

/** Admin request review and request-history access for submitters. */
public final class RequestWorkflowService {
    private final RequestWorkflowRepository workflow;
    private final SessionRequestRepository sessionRequests;
    private final AvailabilityChangeRequestRepository availabilityRequests;
    private final AuthorizationService authorization;
    private final JdbcTransactionManager transactions;
    private final AuditLogRepository auditLogs;
    private final NotificationRepository notifications;
    private final SessionOccurrenceRepository occurrences;
    private final FinalSchedulingValidator finalValidator;
    private final SessionRepository sessions;
    private final TeachingAssignmentRepository assignments;
    private final StudentGroupRepository studentGroups;
    private final StudentGroupMembershipRepository groupMemberships;
    private final ResourceRepository resources;
    private final MaintenancePeriodRepository maintenancePeriods;
    private final ResourceAllocationRepository resourceAllocations;
    private final SchedulingConfigurationRepository schedulingConfigurations;
    private final TimetableRepository timetables;
    private final WeeklyAvailabilityRepository weeklyAvailabilities;
    private final OccurrenceInstructorAssignmentRepository occurrenceAssignments;
    private final ReplacementLinkRepository replacementLinks;
    private static final ZoneId EGYPT_ZONE = ZoneId.of("Africa/Cairo");

    public RequestWorkflowService(RequestWorkflowRepository workflow,
                                  SessionRequestRepository sessionRequests,
                                  AvailabilityChangeRequestRepository availabilityRequests,
                                  AuthorizationService authorization) {
        this.workflow = Objects.requireNonNull(workflow, "workflow");
        this.sessionRequests = Objects.requireNonNull(sessionRequests, "sessionRequests");
        this.availabilityRequests = Objects.requireNonNull(availabilityRequests, "availabilityRequests");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = new JdbcTransactionManager(workflow.databaseConfig());
        this.auditLogs = new AuditLogRepository(workflow.databaseConfig());
        this.notifications = new NotificationRepository(workflow.databaseConfig());
        this.occurrences = new SessionOccurrenceRepository(workflow.databaseConfig());
        this.finalValidator = new FinalSchedulingValidator();
        this.sessions = new SessionRepository(workflow.databaseConfig());
        this.assignments = new TeachingAssignmentRepository(workflow.databaseConfig());
        this.studentGroups = new StudentGroupRepository(workflow.databaseConfig());
        this.groupMemberships = new StudentGroupMembershipRepository(workflow.databaseConfig());
        this.resources = new ResourceRepository(workflow.databaseConfig());
        this.maintenancePeriods = new MaintenancePeriodRepository(workflow.databaseConfig());
        this.resourceAllocations = new ResourceAllocationRepository(workflow.databaseConfig());
        this.schedulingConfigurations = new SchedulingConfigurationRepository(workflow.databaseConfig());
        this.timetables = new TimetableRepository(workflow.databaseConfig());
        this.weeklyAvailabilities = new WeeklyAvailabilityRepository(workflow.databaseConfig());
        this.occurrenceAssignments = new OccurrenceInstructorAssignmentRepository(workflow.databaseConfig());
        this.replacementLinks = new ReplacementLinkRepository(workflow.databaseConfig());
    }

    /** Enables atomic lifecycle decisions, audit entries, and requester notifications. */
    public RequestWorkflowService(RequestWorkflowRepository workflow,
                                  SessionRequestRepository sessionRequests,
                                  AvailabilityChangeRequestRepository availabilityRequests,
                                  AuthorizationService authorization,
                                  JdbcTransactionManager transactions,
                                  AuditLogRepository auditLogs,
                                  NotificationRepository notifications) {
        this.workflow = Objects.requireNonNull(workflow, "workflow");
        this.sessionRequests = Objects.requireNonNull(sessionRequests, "sessionRequests");
        this.availabilityRequests = Objects.requireNonNull(availabilityRequests, "availabilityRequests");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.auditLogs = Objects.requireNonNull(auditLogs, "auditLogs");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.occurrences = new SessionOccurrenceRepository(workflow.databaseConfig());
        this.finalValidator = new FinalSchedulingValidator();
        this.sessions = new SessionRepository(workflow.databaseConfig());
        this.assignments = new TeachingAssignmentRepository(workflow.databaseConfig());
        this.studentGroups = new StudentGroupRepository(workflow.databaseConfig());
        this.groupMemberships = new StudentGroupMembershipRepository(workflow.databaseConfig());
        this.resources = new ResourceRepository(workflow.databaseConfig());
        this.maintenancePeriods = new MaintenancePeriodRepository(workflow.databaseConfig());
        this.resourceAllocations = new ResourceAllocationRepository(workflow.databaseConfig());
        this.schedulingConfigurations = new SchedulingConfigurationRepository(workflow.databaseConfig());
        this.timetables = new TimetableRepository(workflow.databaseConfig());
        this.weeklyAvailabilities = new WeeklyAvailabilityRepository(workflow.databaseConfig());
        this.occurrenceAssignments = new OccurrenceInstructorAssignmentRepository(workflow.databaseConfig());
        this.replacementLinks = new ReplacementLinkRepository(workflow.databaseConfig());
    }

    public List<RequestStatusHistory> findStatusHistoryByRequestId(int requestId) {
        requireRequestVisibility(requestId);
        return workflow.findStatusHistoryByRequestId(requestId);
    }

    public List<RequestValidationRecord> findValidationRecordsByRequestId(int requestId) {
        requireRequestVisibility(requestId);
        return workflow.findValidationRecordsByRequestId(requestId);
    }

    /** Updates review metadata only; this operation does not append status history. */
    public void updateStatus(int requestId, RequestStatus status,
                             String decisionNotes, LocalDateTime reviewedAt) {
        requireAdmin();
        throw new UnsupportedOperationException(
                "Request decisions must use the atomic reject operation; approvals require final application");
    }

    /** Updates status and adds the supplied history row atomically through the repository. */
    public int updateStatusWithHistory(int requestId, String decisionNotes,
                                       LocalDateTime reviewedAt, RequestStatusHistory history) {
        requireAdmin();
        throw new UnsupportedOperationException(
                "Use reject for a supported decision; Approved requires final application and validation");
    }

    /** Applies a validated request and records its decision in one transaction. */
    public void approve(int requestId, String decisionNotes) {
        Admin admin = requireAdmin();
        try {
            transactions.execute(() -> {
                RequestWorkflowRepository.LockedRequest locked =
                        workflow.lockRequestForDecision(requestId);
                requirePending(locked.status());
                Request request = findRequest(requestId);
                verifySubtype(locked, request);
                FinalValidationResult validation = validateLockedRequest(request);
                if (validation.outcome() != FinalValidationResult.Outcome.VALID) {
                    throw new FinalValidationFailure(validation);
                }
                LocalDateTime now = LocalDateTime.now(EGYPT_ZONE);
                applyApprovedRequest(request, admin, now);
                int adminId = Objects.requireNonNull(admin.userId(), "Admin userId");
                workflow.completeApprovalWithHistory(locked, adminId, decisionNotes, now,
                        new RequestStatusHistory(null, requestId, RequestStatus.Pending,
                                RequestStatus.Approved, adminId, now, decisionNotes));
                auditLogs.insert(new AuditLog(null, adminId, "ApproveRequest", "Request",
                        requestId, RequestStatus.Pending.name(), RequestStatus.Approved.name(), now));
                notifications.insert(new Notification(null, request.submittedBy().userId(),
                        "Request approved", "Your request was approved and applied.",
                        "RequestApproved", requestId, request instanceof SessionRequest sr
                                ? sr.occurrenceId() : null, now, false, null));
                return null;
            });
        } catch (FinalValidationFailure failure) {
            if (failure.result().outcome() == FinalValidationResult.Outcome.FAILED) {
                recordFinalFailure(requestId, admin, failure.result());
            }
            throw new IllegalStateException((failure.result().outcome()
                    == FinalValidationResult.Outcome.FAILED ? "Final validation failed: "
                    : "Final validation is incomplete: ")
                    + String.join("; ", failure.result().reasons()));
        }
    }

    /**
     * Runs read-only final validation in an outer transaction. Business failure is recorded
     * only after that transaction has rolled back; incomplete evidence is never recorded as
     * a business failure.
     */
    public FinalValidationResult validateBeforeApproval(int requestId) {
        Admin admin = requireAdmin();
        try {
            return transactions.execute(() -> {
                RequestWorkflowRepository.LockedRequest locked =
                        workflow.lockRequestForDecision(requestId);
                requirePending(locked.status());
                Request request = findRequest(requestId);
                verifySubtype(locked, request);
                FinalValidationResult result = validateLockedRequest(request);
                if (result.outcome() == FinalValidationResult.Outcome.FAILED) {
                    throw new FinalValidationFailure(result);
                }
                return result;
            });
        } catch (FinalValidationFailure failure) {
            if (failure.result().outcome() == FinalValidationResult.Outcome.FAILED) {
                recordFinalFailure(requestId, admin, failure.result());
            }
            return failure.result();
        }
    }

    private void verifySubtype(RequestWorkflowRepository.LockedRequest locked, Request request) {
        if (locked.hasSessionRequest() == locked.hasAvailabilityRequest()
                || (request instanceof SessionRequest) != locked.hasSessionRequest()) {
            throw new IllegalStateException("Request subtype mapping is inconsistent for " + locked.requestId());
        }
        if (!(request instanceof SessionRequest) && !(request instanceof AvailabilityChangeRequest)) {
            throw new IllegalStateException("Unsupported request type: " + request.getClass().getName());
        }
    }

    private FinalValidationResult validateLockedRequest(Request request) {
        List<SessionOccurrence> current = currentOccurrencesFor(request);
        FinalSchedulingValidator.ResourceEvidence evidence = request instanceof ResourceChangeRequest rc
                ? resourceEvidenceFor(rc, current)
                : request instanceof SessionRequest sr ? sessionEvidenceFor(sr, current)
                : request instanceof AvailabilityChangeRequest ac ? availabilityEvidenceFor(ac) : null;
        if (request instanceof ReplacementSessionRequest replacement) {
            // Serialize all UniCal approvals for this original occurrence before the
            // status-blind UC-28 duplicate checks. The migration trigger uses this lock.
            replacementLinks.acquireOccurrenceLocks(replacement.originalOccurrenceId());
            if (replacementLinks.findByOriginalOccurrenceId(replacement.originalOccurrenceId()).isPresent()) {
                return new FinalValidationResult(FinalValidationResult.Outcome.FAILED,
                        List.of("A replacement session already exists for the original occurrence"));
            }
            List<ReplacementSessionRequest> prior = sessionRequests
                    .findByType(SessionRequestType.ReplacementSession).stream()
                    .filter(ReplacementSessionRequest.class::isInstance)
                    .map(ReplacementSessionRequest.class::cast).toList();
            FinalValidationResult cardinality = finalValidator.validateReplacementCardinality(replacement, prior);
            if (cardinality.outcome() != FinalValidationResult.Outcome.VALID) return cardinality;
        }
        if (request instanceof com.unical.model.AdditionalSessionRequest additional
                && additional.proposedResourceId() == null) {
            return new FinalValidationResult(FinalValidationResult.Outcome.INCOMPLETE,
                    List.of("Additional Session has no explicitly selected resource"));
        }
        return finalValidator.validate(request, current, LocalDate.now(EGYPT_ZONE), evidence);
    }

    private void recordFinalFailure(int requestId, Admin admin, FinalValidationResult result) {
        RequestValidationRecord record = new RequestValidationRecord(null, requestId,
                com.unical.model.ValidationStage.Final, com.unical.model.ValidationResult.Failed,
                String.join("; ", result.reasons()), LocalDateTime.now(EGYPT_ZONE), admin.userId());
        transactions.execute(() -> workflow.insertValidationRecord(record));
    }

    private void applyApprovedRequest(Request request, Admin admin, LocalDateTime now) {
        if (request instanceof SessionModificationRequest modification) {
            applyModification(modification, admin, now);
        } else if (request instanceof OccurrenceCancellationRequest cancellation) {
            applyCancellation(cancellation, admin, now);
        } else if (request instanceof ReplacementSessionRequest replacement) {
            applyReplacement(replacement, admin, now);
        } else if (request instanceof ResourceChangeRequest resourceChange) {
            applyResourceChange(resourceChange, admin, now);
        } else if (request instanceof AvailabilityChangeRequest availabilityChange) {
            applyAvailabilityChange(availabilityChange, admin, now);
        } else if (request instanceof com.unical.model.AdditionalSessionRequest additional) {
            applyAdditionalSession(additional, admin, now);
        } else {
            throw new IllegalStateException("Unsupported approval request type: " + request.getClass().getName());
        }
    }

    private void applyModification(SessionModificationRequest request, Admin admin, LocalDateTime now) {
        List<SessionOccurrence> all = occurrences.findBySessionId(request.sessionId());
        List<SessionOccurrence> resulting = finalValidator.resolveModifiedOccurrences(
                request, all, LocalDate.now(EGYPT_ZONE));
        for (SessionOccurrence next : resulting) {
            SessionOccurrence previous = all.stream().filter(v -> Objects.equals(v.occurrenceId(), next.occurrenceId()))
                    .findFirst().orElseThrow();
            occurrences.update(next);
            sessions.insertOccurrenceHistory(history(request.requestId(), request.sessionId(), next,
                    admin, request.changeScope(), "SessionModification", occurrenceValues(previous),
                    occurrenceValues(next), now));
            notifyGroupStudents(request.sessionId(), next, request.requestId(), "Session updated",
                    "A scheduled session was updated.", "SessionUpdated", now);
        }
        auditApplied(admin, request, "ApplySessionModification", now,
                "Updated " + resulting.size() + " scheduled occurrence(s)");
    }

    private void applyCancellation(OccurrenceCancellationRequest request, Admin admin, LocalDateTime now) {
        SessionOccurrence previous = occurrences.findById(request.occurrenceId())
                .orElseThrow(() -> new IllegalStateException("Cancellation occurrence disappeared"));
        SessionOccurrence cancelled = new SessionOccurrence(previous.occurrenceId(), previous.sessionId(),
                previous.occurrenceDate(), previous.startTime(), com.unical.model.OccurrenceStatus.Cancelled,
                previous.createdAt());
        occurrences.update(cancelled);
        ResourceAllocation activeAllocation = resourceAllocations.findActiveByOccurrenceId(previous.occurrenceId())
                .orElseThrow(() -> new IllegalStateException(
                        "Cancellation target no longer has its required active resource allocation"));
        resourceAllocations.release(activeAllocation.allocationId(), now);
        sessions.insertOccurrenceHistory(history(request.requestId(), previous.sessionId(), cancelled,
                admin, com.unical.model.ChangeScope.OneOccurrence, "OccurrenceCancellation",
                occurrenceValues(previous), occurrenceValues(cancelled), now));
        notifyGroupStudents(previous.sessionId(), cancelled, request.requestId(), "Session cancelled",
                "A scheduled session occurrence was cancelled.", "OccurrenceCancelled", now);
        auditApplied(admin, request, "CancelOccurrence", now, occurrenceValues(previous) + " -> Cancelled");
    }

    private void applyReplacement(ReplacementSessionRequest request, Admin admin, LocalDateTime now) {
        SessionOccurrence original = occurrences.findById(request.originalOccurrenceId())
                .orElseThrow(() -> new IllegalStateException("Original occurrence disappeared"));
        Session originalSession = sessions.findById(original.sessionId())
                .orElseThrow(() -> new IllegalStateException("Original session disappeared"));
        FinalSchedulingValidator.ResourceEvidence evidence = sessionEvidenceFor(request, List.of(original));
        if (evidence == null || evidence.resource() == null) {
            throw new IllegalStateException("Replacement resource evidence is incomplete");
        }
        Session newSession = new Session(null, originalSession.timetableId(),
                originalSession.assignmentGroupId(), com.unical.model.RecurrenceType.OneTime, null, null);
        int sessionId = sessions.insert(newSession);
        SessionOccurrence newOccurrence = new SessionOccurrence(null, sessionId, request.proposedDate(),
                request.proposedStartTime(), com.unical.model.OccurrenceStatus.Scheduled, now);
        int occurrenceId = occurrences.insert(newOccurrence);
        // The new identity is unknown until insert. The original lock above is held
        // for this transaction; reject an unexpected lower identity rather than
        // acquire locks out of the trigger's global ascending order.
        if (occurrenceId <= original.occurrenceId()) {
            throw new IllegalStateException("Replacement occurrence identity does not preserve lock ordering");
        }
        replacementLinks.acquireOccurrenceLocks(original.occurrenceId(), occurrenceId);
        int resourceId = request.proposedResourceId() == null
                ? evidence.resource().resourceId() : request.proposedResourceId();
        resourceAllocations.insert(new ResourceAllocation(null, occurrenceId, resourceId, now, null,
                com.unical.model.AllocationStatus.Active));
        replacementLinks.insert(new com.unical.model.ReplacementLink(null, original.occurrenceId(),
                occurrenceId, now));
        sessions.insertOccurrenceHistory(history(request.requestId(), sessionId,
                new SessionOccurrence(occurrenceId, sessionId, request.proposedDate(),
                        request.proposedStartTime(), com.unical.model.OccurrenceStatus.Scheduled, now),
                admin, com.unical.model.ChangeScope.OneOccurrence, "ReplacementCreated", null,
                "originalOccurrenceId=" + original.occurrenceId() + ";resourceId=" + resourceId, now));
        notifyGroupStudents(sessionId, new SessionOccurrence(occurrenceId, sessionId,
                request.proposedDate(), request.proposedStartTime(),
                com.unical.model.OccurrenceStatus.Scheduled, now), request.requestId(),
                "Replacement session scheduled", "A replacement session was scheduled.",
                "ReplacementCreated", now);
        auditApplied(admin, request, "CreateReplacementSession", now,
                "replacementOccurrenceId=" + occurrenceId + ";originalOccurrenceId=" + original.occurrenceId());
    }

    private void applyResourceChange(ResourceChangeRequest request, Admin admin, LocalDateTime now) {
        List<SessionOccurrence> all = occurrences.findBySessionId(request.sessionId());
        List<SessionOccurrence> affected = new ResourceChangeSubmissionValidator().resolveOccurrences(
                request.changeScope(), request.sessionId(), request.occurrenceId(), request.effectiveFromDate(),
                request.selectedOccurrenceIds(), all, LocalDate.now(EGYPT_ZONE));
        for (SessionOccurrence occurrence : affected) {
            ResourceAllocation old = resourceAllocations.findActiveByOccurrenceId(occurrence.occurrenceId())
                    .orElseThrow(() -> new IllegalStateException("Active resource allocation disappeared"));
            resourceAllocations.release(old.allocationId(), now);
            resourceAllocations.insert(new ResourceAllocation(null, occurrence.occurrenceId(),
                    request.proposedResourceId(), now, null, com.unical.model.AllocationStatus.Active));
            sessions.insertOccurrenceHistory(history(request.requestId(), occurrence.sessionId(), occurrence,
                    admin, request.changeScope(), "ResourceChange", "resourceId=" + old.resourceId(),
                    "resourceId=" + request.proposedResourceId(), now));
            notifyGroupStudents(occurrence.sessionId(), occurrence, request.requestId(), "Session resource updated",
                    "The resource for a scheduled session was updated.", "ResourceChanged", now);
        }
        auditApplied(admin, request, "ApplyResourceChange", now,
                "Updated allocations for " + affected.size() + " occurrence(s)");
    }

    private void applyAvailabilityChange(AvailabilityChangeRequest request, Admin admin, LocalDateTime now) {
        int instructorId = Objects.requireNonNull(request.submittedBy().userId(), "requester userId");
        WeeklyAvailability current = weeklyAvailabilities.findCurrentByInstructorId(instructorId)
                .orElseThrow(() -> new IllegalStateException("Current availability version is missing"));
        List<com.unical.model.AvailabilitySlot> slots = request.proposedSlots().stream()
                .map(slot -> new com.unical.model.AvailabilitySlot(null, slot.day(), slot.startTime(), slot.endTime()))
                .toList();
        WeeklyAvailability replacement = new WeeklyAvailability(null, instructorId, now,
                request.effectiveFromDate(), null, true, slots);
        int availabilityId = weeklyAvailabilities.replaceCurrent(replacement);
        auditLogs.insert(new AuditLog(null, admin.userId(), "ApplyAvailabilityChange",
                "WeeklyAvailability", availabilityId,
                "availabilityId=" + current.availabilityId(),
                "effectiveFrom=" + request.effectiveFromDate() + ";slots=" + slots, now));
    }

    private void applyAdditionalSession(com.unical.model.AdditionalSessionRequest request,
                                        Admin admin, LocalDateTime now) {
        if (request.proposedResourceId() == null) {
            throw new IllegalStateException("An Additional Session requires an explicitly selected resource");
        }
        FinalSchedulingValidator.ResourceEvidence evidence = sessionEvidenceFor(request, List.of());
        if (evidence == null || evidence.targetSession() == null) {
            throw new IllegalStateException("Additional Session timetable evidence is incomplete");
        }
        Session session = new Session(null, evidence.targetSession().timetableId(), request.assignmentGroupId(),
                com.unical.model.RecurrenceType.OneTime, null, null);
        int sessionId = sessions.insert(session);
        int occurrenceId = occurrences.insert(new SessionOccurrence(null, sessionId, request.proposedDate(),
                request.proposedStartTime(), com.unical.model.OccurrenceStatus.Scheduled, now));
        resourceAllocations.insert(new ResourceAllocation(null, occurrenceId, request.proposedResourceId(),
                now, null, com.unical.model.AllocationStatus.Active));
        sessions.insertOccurrenceHistory(history(request.requestId(), sessionId,
                new SessionOccurrence(occurrenceId, sessionId, request.proposedDate(), request.proposedStartTime(),
                        com.unical.model.OccurrenceStatus.Scheduled, now), admin,
                com.unical.model.ChangeScope.OneOccurrence, "AdditionalSessionCreated", null,
                "assignmentGroupId=" + request.assignmentGroupId() + ";resourceId="
                        + request.proposedResourceId(), now));
        notifyGroupStudents(sessionId, new SessionOccurrence(occurrenceId, sessionId, request.proposedDate(),
                request.proposedStartTime(), com.unical.model.OccurrenceStatus.Scheduled, now),
                request.requestId(), "Additional session scheduled", "An additional session was scheduled.",
                "AdditionalSessionCreated", now);
        auditApplied(admin, request, "CreateAdditionalSession", now,
                "sessionId=" + sessionId + ";occurrenceId=" + occurrenceId);
    }

    private static SessionChangeHistory history(Integer requestId, Integer sessionId,
            SessionOccurrence occurrence, Admin admin, com.unical.model.ChangeScope scope,
            String type, String previous, String next, LocalDateTime now) {
        return new SessionChangeHistory(null, sessionId, occurrence.occurrenceId(), requestId,
                admin.userId(), type, scope, previous, next, now);
    }

    private void auditApplied(Admin admin, Request request, String action,
                              LocalDateTime at, String details) {
        auditLogs.insert(new AuditLog(null, admin.userId(), action, "Request", request.requestId(),
                null, details, at));
    }

    private void notifyGroupStudents(int sessionId, SessionOccurrence occurrence, int requestId,
                                     String title, String message, String type, LocalDateTime now) {
        Session session = sessions.findById(sessionId).orElse(null);
        if (session == null) return;
        com.unical.model.Timetable timetable = timetables.findById(session.timetableId()).orElse(null);
        if (timetable == null || timetable.semester() == null) return;
        TeachingAssignmentGroup link = assignments.findAll().stream()
                .flatMap(value -> value.groups().stream())
                .filter(value -> Objects.equals(value.assignmentGroupId(), session.assignmentGroupId()))
                .findFirst().orElse(null);
        if (link == null) return;
        for (com.unical.model.StudentGroupMembership membership : groupMemberships
                .findByGroupIdAndSemesterId(link.groupId(), timetable.semester().semesterId())) {
            if (!membership.active() || membership.startDate().isAfter(occurrence.occurrenceDate())
                    || (membership.endDate() != null && membership.endDate().isBefore(occurrence.occurrenceDate()))) {
                continue;
            }
            notifications.insert(new Notification(null, membership.studentId(), title, message,
                    type, requestId, occurrence.occurrenceId(), now, false, null));
        }
    }

    private static String occurrenceValues(SessionOccurrence value) {
        return "date=" + value.occurrenceDate() + ";startTime=" + value.startTime()
                + ";status=" + value.status();
    }

    private List<com.unical.model.SessionOccurrence> currentOccurrencesFor(Request request) {
        if (request instanceof ResourceChangeRequest resourceChange) {
            return resourceChange.sessionId() == null ? List.of()
                    : occurrences.findBySessionId(resourceChange.sessionId());
        }
        if (request instanceof SessionRequest sessionRequest) {
            if (sessionRequest.sessionId() != null) {
                return occurrences.findBySessionId(sessionRequest.sessionId());
            }
            Integer targetId = sessionRequest.occurrenceId();
            if (request instanceof ReplacementSessionRequest replacement) {
                targetId = replacement.originalOccurrenceId();
            }
            if (targetId != null) {
                return occurrences.findById(targetId).map(List::of).orElseGet(List::of);
            }
        }
        return List.of();
    }

    private FinalSchedulingValidator.ResourceEvidence resourceEvidenceFor(
            ResourceChangeRequest request, List<SessionOccurrence> affectedCandidates) {
        if (request.sessionId() == null) return null;
        Session session = sessions.findById(request.sessionId()).orElse(null);
        if (session == null) return null;
        List<TeachingAssignment> allAssignments = assignments.findAll();
        List<TeachingAssignment> matches = allAssignments.stream()
                .filter(assignment -> assignment.groups().stream().anyMatch(group ->
                        Objects.equals(group.assignmentGroupId(), session.assignmentGroupId())))
                .toList();
        if (matches.size() != 1) return null;
        TeachingAssignment assignment = matches.getFirst();
        TeachingAssignmentGroup assignmentGroup = assignment.groups().stream()
                .filter(group -> Objects.equals(group.assignmentGroupId(), session.assignmentGroupId()))
                .findFirst().orElse(null);
        if (assignmentGroup == null) return null;
        StudentGroup group = studentGroups.findById(assignmentGroup.groupId()).orElse(null);
        Resource resource = request.proposedResourceId() == null ? null
                : resources.findById(request.proposedResourceId()).orElse(null);
        List<com.unical.model.MaintenancePeriod> maintenance = resource == null ? List.of()
                : maintenancePeriods.findByResourceId(resource.resourceId());
        List<ResourceAllocation> allocations = resource == null ? List.of()
                : resourceAllocations.findByResourceId(resource.resourceId());
        java.util.Map<Integer, SessionOccurrence> allocationOccurrenceMap = new java.util.HashMap<>();
        for (ResourceAllocation allocation : allocations) {
            if (allocation.status() != com.unical.model.AllocationStatus.Active) continue;
            occurrences.findById(allocation.occurrenceId()).ifPresent(value ->
                    allocationOccurrenceMap.put(value.occurrenceId(), value));
        }
        com.unical.model.SchedulingConfiguration configuration =
                schedulingConfigurations.findActive().orElse(null);
        var timetable = timetables.findById(session.timetableId()).orElse(null);
        com.unical.model.Semester semester = timetable == null ? null : timetable.semester();
        List<Session> timetableSessions = sessions.findByTimetableId(session.timetableId());
        List<SessionOccurrence> timetableOccurrences = occurrences.findByTimetableId(session.timetableId());
        java.util.Map<Integer, Integer> instructorOverrides = occurrenceAssignments
                .findCurrentByTimetableId(session.timetableId()).stream()
                .collect(java.util.stream.Collectors.toMap(
                        com.unical.model.OccurrenceInstructorAssignment::occurrenceId,
                        com.unical.model.OccurrenceInstructorAssignment::instructorId));
        java.util.Set<Integer> instructorIds = instructorsNeedingAvailability(
                assignment.instructorId(), affectedCandidates, instructorOverrides);
        java.util.Map<Integer, List<WeeklyAvailability>> versions = new java.util.HashMap<>();
        for (Integer instructorId : instructorIds) {
            versions.put(instructorId, weeklyAvailabilities.findVersionsByInstructorId(instructorId));
        }
        return new FinalSchedulingValidator.ResourceEvidence(assignment, group, resource,
                maintenance, allocations, allocationOccurrenceMap, configuration, semester, versions,
                session, timetableSessions, timetableOccurrences, allAssignments, instructorOverrides);
    }

    private FinalSchedulingValidator.ResourceEvidence sessionEvidenceFor(
            SessionRequest request, List<SessionOccurrence> candidates) {
        return sessionEvidenceFor(request, candidates, null);
    }

    private FinalSchedulingValidator.ResourceEvidence sessionEvidenceFor(
            SessionRequest request, List<SessionOccurrence> candidates, Integer resourceIdOverride) {
        Session targetSession = request.sessionId() == null ? null
                : sessions.findById(request.sessionId()).orElse(null);
        Integer groupLinkId = targetSession == null ? null : targetSession.assignmentGroupId();
        if (request instanceof com.unical.model.AdditionalSessionRequest additional) {
            groupLinkId = additional.assignmentGroupId();
        } else if (targetSession == null && request instanceof ReplacementSessionRequest replacement) {
            SessionOccurrence original = occurrences.findById(replacement.originalOccurrenceId()).orElse(null);
            targetSession = original == null ? null : sessions.findById(original.sessionId()).orElse(null);
            groupLinkId = targetSession == null ? null : targetSession.assignmentGroupId();
        }
        if (groupLinkId == null) return null;
        final Integer lookupGroupLinkId = groupLinkId;
        List<TeachingAssignment> allAssignments = assignments.findAll();
        List<TeachingAssignment> matches = allAssignments.stream()
                .filter(value -> value.groups().stream().anyMatch(link ->
                        Objects.equals(link.assignmentGroupId(), lookupGroupLinkId))).toList();
        if (matches.size() != 1) return null;
        TeachingAssignment assignment = matches.getFirst();
        TeachingAssignmentGroup groupLink = assignment.groups().stream()
                .filter(value -> Objects.equals(value.assignmentGroupId(), lookupGroupLinkId))
                .findFirst().orElse(null);
        if (groupLink == null) return null;
        StudentGroup group = studentGroups.findById(groupLink.groupId()).orElse(null);
        if (targetSession == null) {
            var published = timetables.findPublishedBySemesterId(assignment.semesterId()).orElse(null);
            if (published == null) return null;
            targetSession = new Session(-1, published.timetableId(), lookupGroupLinkId,
                    com.unical.model.RecurrenceType.OneTime, null, null);
        }
        var timetable = timetables.findById(targetSession.timetableId()).orElse(null);
        if (timetable == null) return null;
        Integer resourceId = resourceIdOverride == null ? request.proposedResourceId() : resourceIdOverride;
        Resource resource = resourceId == null ? null : resources.findById(resourceId).orElse(null);
        if (resource == null && !candidates.isEmpty()) {
            var currentAllocation = resourceAllocations.findActiveByOccurrenceId(
                    candidates.getFirst().occurrenceId()).orElse(null);
            if (currentAllocation != null) resource = resources.findById(currentAllocation.resourceId()).orElse(null);
        }
        List<ResourceAllocation> allocations = resource == null ? List.of()
                : resourceAllocations.findByResourceId(resource.resourceId());
        java.util.Map<Integer, SessionOccurrence> allocationOccurrences = new java.util.HashMap<>();
        for (ResourceAllocation allocation : allocations) {
            if (allocation.status() == com.unical.model.AllocationStatus.Active) {
                occurrences.findById(allocation.occurrenceId()).ifPresent(value ->
                        allocationOccurrences.put(value.occurrenceId(), value));
            }
        }
        List<Session> timetableSessions = sessions.findByTimetableId(targetSession.timetableId());
        List<SessionOccurrence> timetableOccurrences = occurrences.findByTimetableId(targetSession.timetableId());
        java.util.Map<Integer, Integer> overrides = occurrenceAssignments
                .findCurrentByTimetableId(targetSession.timetableId()).stream()
                .collect(java.util.stream.Collectors.toMap(
                        com.unical.model.OccurrenceInstructorAssignment::occurrenceId,
                        com.unical.model.OccurrenceInstructorAssignment::instructorId));
        java.util.Set<Integer> instructorsToLoad = instructorsNeedingAvailability(
                assignment.instructorId(), candidates, overrides);
        java.util.Map<Integer, List<WeeklyAvailability>> availabilityVersions = new java.util.HashMap<>();
        for (Integer instructorId : instructorsToLoad) {
            availabilityVersions.put(instructorId,
                    weeklyAvailabilities.findVersionsByInstructorId(instructorId));
        }
        return new FinalSchedulingValidator.ResourceEvidence(assignment, group, resource,
                resource == null ? List.of() : maintenancePeriods.findByResourceId(resource.resourceId()),
                allocations, allocationOccurrences, schedulingConfigurations.findActive().orElse(null),
                timetable.semester(), availabilityVersions, targetSession,
                timetableSessions, timetableOccurrences, allAssignments, overrides);
    }

    static java.util.Set<Integer> instructorsNeedingAvailability(
            int assignmentInstructorId, List<SessionOccurrence> affectedCandidates,
            java.util.Map<Integer, Integer> occurrenceOverrides) {
        java.util.Set<Integer> instructorIds = new java.util.LinkedHashSet<>();
        instructorIds.add(assignmentInstructorId);
        for (SessionOccurrence occurrence : affectedCandidates) {
            Integer override = occurrenceOverrides.get(occurrence.occurrenceId());
            if (override != null) instructorIds.add(override);
        }
        return java.util.Set.copyOf(instructorIds);
    }

    private FinalSchedulingValidator.ResourceEvidence availabilityEvidenceFor(
            AvailabilityChangeRequest request) {
        List<com.unical.model.Timetable> published = timetables.findAll().stream()
                .filter(value -> value.status() == com.unical.model.TimetableStatus.Published).toList();
        List<SessionOccurrence> allOccurrences = new java.util.ArrayList<>();
        List<Session> allSessions = new java.util.ArrayList<>();
        java.util.Map<Integer, Integer> overrides = new java.util.HashMap<>();
        for (com.unical.model.Timetable timetable : published) {
            allOccurrences.addAll(occurrences.findByTimetableId(timetable.timetableId()));
            allSessions.addAll(sessions.findByTimetableId(timetable.timetableId()));
            occurrenceAssignments.findCurrentByTimetableId(timetable.timetableId()).forEach(value ->
                    overrides.put(value.occurrenceId(), value.instructorId()));
        }
        TeachingAssignment assignment = assignments.findAll().stream()
                .filter(value -> value.instructorId() == request.submittedBy().userId())
                .filter(value -> value.status() == com.unical.model.AssignmentStatus.Approved)
                .findFirst().orElse(null);
        java.util.Map<Integer, List<WeeklyAvailability>> availability = assignment == null
                ? java.util.Map.of() : java.util.Map.of(request.submittedBy().userId(),
                        weeklyAvailabilities.findVersionsByInstructorId(request.submittedBy().userId()));
        return new FinalSchedulingValidator.ResourceEvidence(assignment, null, null,
                List.of(), List.of(), java.util.Map.of(), schedulingConfigurations.findActive().orElse(null),
                published.stream().map(com.unical.model.Timetable::semester).filter(Objects::nonNull)
                        .findFirst().orElse(null), availability, null, allSessions, allOccurrences,
                assignments.findAll(), overrides, !published.isEmpty());
    }

    private static final class FinalValidationFailure extends RuntimeException {
        private final FinalValidationResult result;
        private FinalValidationFailure(FinalValidationResult result) {
            super(String.join("; ", result.reasons()));
            this.result = result;
        }
        private FinalValidationResult result() { return result; }
    }

    /** Rejects a Pending request; status, history, audit, and notification commit together. */
    public int reject(int requestId, String decisionNotes) {
        Admin admin = requireAdmin();
        return transactions.execute(() -> {
            RequestWorkflowRepository.LockedRequest locked = workflow.lockRequestForDecision(requestId);
            requirePending(locked.status());
            Request request = findRequest(requestId);
            requirePending(request);
            LocalDateTime now = LocalDateTime.now();
            RequestStatusHistory history = new RequestStatusHistory(null, requestId,
                    RequestStatus.Pending, RequestStatus.Rejected, admin.userId(), now, decisionNotes);
            int historyId = workflow.updateStatusWithHistory(requestId, admin.userId(),
                    decisionNotes, now, history);
            writeLifecycleSideEffects(admin, request, RequestStatus.Rejected, decisionNotes, now);
            return historyId;
        });
    }

    /** Withdraws only the signed-in instructor's Pending request. */
    public int withdraw(int requestId) {
        User actor = authorization.requireOwnPermittedData();
        Instructor instructor = asInstructor(actor);
        return transactions.execute(() -> {
            RequestWorkflowRepository.LockedRequest locked = workflow.lockRequestForDecision(requestId);
            requirePending(locked.status());
            Request request = findRequest(requestId);
            if (!Objects.equals(request.submittedBy().userId(), instructor.userId())) {
                throw new SecurityException("Only the original requester may withdraw this request");
            }
            requirePending(request);
            LocalDateTime now = LocalDateTime.now();
            RequestStatusHistory history = new RequestStatusHistory(null, requestId,
                    RequestStatus.Pending, RequestStatus.Cancelled, instructor.userId(), now,
                    "Withdrawn by requester");
            int historyId = workflow.updateStatusWithHistory(requestId, null, null, now, history);
            writeLifecycleSideEffects(instructor, request, RequestStatus.Cancelled,
                    "Withdrawn by requester", now);
            return historyId;
        });
    }

    private Request findRequest(int requestId) {
        Optional<SessionRequest> session = sessionRequests.findById(requestId);
        Optional<AvailabilityChangeRequest> availability = availabilityRequests.findById(requestId);
        if (session.isPresent() && availability.isPresent()) {
            throw new IllegalStateException("Request ID " + requestId + " exists in multiple request types");
        }
        return session.<Request>map(value -> value).orElseGet(() -> availability
                .orElseThrow(() -> new IllegalArgumentException("Request " + requestId + " does not exist")));
    }

    private static void requirePending(Request request) {
        if (request.status() != RequestStatus.Pending) {
            throw new IllegalStateException("Only Pending requests may be reviewed or withdrawn");
        }
    }

    private static void requirePending(RequestStatus status) {
        if (status != RequestStatus.Pending) {
            throw new IllegalStateException("Only Pending requests may be reviewed or withdrawn");
        }
    }

    private void writeLifecycleSideEffects(User actor, Request request, RequestStatus status,
                                           String notes, LocalDateTime at) {
        int actorId = Objects.requireNonNull(actor.userId(), "actor userId");
        int requestId = Objects.requireNonNull(request.requestId(), "requestId");
        auditLogs.insert(new AuditLog(null, actorId,
                status == RequestStatus.Rejected ? "RejectRequest" : "WithdrawRequest",
                "Request", requestId, RequestStatus.Pending.name(), status.name(), at));
        String title = status == RequestStatus.Rejected ? "Request rejected" : "Request withdrawn";
        String message = status == RequestStatus.Rejected
                ? "Your request was rejected." + (notes == null || notes.isBlank() ? "" : " " + notes)
                : "Your request was withdrawn.";
        notifications.insert(new Notification(null, request.submittedBy().userId(), title,
                message, status == RequestStatus.Rejected ? "RequestRejected" : "RequestCancelled",
                requestId, null, at, false, null));
    }

    /** Inserts caller-supplied validation data, attributed to the signed-in Admin. */
    public int recordValidation(RequestValidationRecord record) {
        Admin admin = requireAdmin();
        Objects.requireNonNull(record, "record");
        if (record.validationId() != null) {
            throw new IllegalArgumentException("validationId must be null for a new validation record");
        }
        RequestValidationRecord attributedRecord = new RequestValidationRecord(null,
                record.requestId(), record.validationStage(), record.validationResult(),
                record.details(), record.checkedAt(), admin.userId());
        return workflow.insertValidationRecord(attributedRecord);
    }

    private void requireRequestVisibility(int requestId) {
        User actor = authorization.requireOwnPermittedData();
        if (actor instanceof Admin) return;
        Instructor instructor = asInstructor(actor);

        Optional<SessionRequest> sessionRequest = sessionRequests.findById(requestId);
        if (sessionRequest.isPresent()) {
            if (Objects.equals(sessionRequest.get().submittedBy().userId(), instructor.userId())) return;
            throw new SecurityException("Request history is visible only to its submitter or an Admin");
        }

        Optional<AvailabilityChangeRequest> availabilityRequest = availabilityRequests.findById(requestId);
        if (availabilityRequest.isPresent()
                && Objects.equals(availabilityRequest.get().submittedBy().userId(), instructor.userId())) {
            return;
        }
        throw new SecurityException("Request history is visible only to its submitter or an Admin");
    }

    private Admin requireAdmin() {
        User actor = authorization.requireAdminForRequestDecision();
        if (!(actor instanceof Admin admin) || admin.userId() == null) {
            throw new SecurityException("A persisted Admin account is required for request workflow changes");
        }
        return admin;
    }

    private static Instructor asInstructor(User actor) {
        if (!(actor instanceof Doctor) && !(actor instanceof LabSupervisor)) {
            throw new SecurityException("Only request submitters may view their request history");
        }
        if (actor.userId() == null) {
            throw new IllegalStateException("The signed-in instructor has no persisted user ID");
        }
        return (Instructor) actor;
    }
}
